package com.aurel.home

import java.time.LocalDate
import java.time.ZoneOffset

/**
 * The rules of a monitored series, in the way Sonarr works: which episodes are wanted, when to look
 * for them, which release is acceptable and when a download counts as failed. Pure Kotlin, unit tested;
 * [SeriesTracker] keeps the state in series.json and does the network calls.
 *
 * The clock has two steps. Every [checkDelay] a series' episode list is read again; an episode that has
 * aired, is monitored and is not in the library becomes *wanted* ("confirmed"). From then on it is
 * searched every [SEARCH_MS] until an acceptable release is found.
 */
object SeriesCore {
    const val CHECK_MS = 30 * 60_000L
    const val QUIET_CHECK_MS = 6 * 3_600_000L
    const val SEARCH_MS = 15 * 60_000L
    const val UPGRADE_MS = 6 * 3_600_000L
    /** A season pack that was not found or not good enough is looked for again after this; episodes are searched meanwhile. */
    const val PACK_RETRY_MS = 6 * 3_600_000L
    const val HOUR = 3_600_000L
    const val DAY = 24 * HOUR

    /** What to monitor when a series is added. */
    enum class Monitor(val key: String) {
        ALL("all"), FUTURE("future"), MISSING("missing"), FIRST("first"), NONE("none");

        companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } ?: FUTURE }
    }

    data class Episode(val season: Int, val episode: Int, val title: String, val released: Long?) {
        val key get() = key(season, episode)
    }

    fun key(season: Int, episode: Int) = "$season:$episode"

    /** What a screen shows next to an episode. */
    enum class Status { HAVE, UPGRADABLE, DOWNLOADING, WANTED, UNAIRED, UNMONITORED }

    /** "2024-05-12", "2024-05-12T00:00:00.000Z": the instant, or null when there is no date. */
    fun parseReleased(s: String?): Long? {
        if (s.isNullOrBlank() || s == "null" || s.length < 10) return null
        val date = runCatching { LocalDate.parse(s.take(10)) }.getOrNull() ?: return null
        val time = runCatching { java.time.Instant.parse(s).toEpochMilli() }.getOrNull()
        return time ?: date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    }

    /**
     * Cinemeta gives an air date at midnight UTC: nothing is out yet at that moment, so an episode
     * counts as aired [GRACE_MS] after it. Episodes without a date are not aired.
     */
    const val GRACE_MS = 12 * HOUR
    fun aired(e: Episode, now: Long) = e.released != null && e.released + GRACE_MS <= now

    /** The episodes to monitor for a new series; [have] are the "s:e" keys already in the library. Specials (season 0) are never monitored on their own. */
    fun initialMonitored(mode: Monitor, episodes: List<Episode>, have: Set<String>, now: Long): Set<String> {
        val regular = episodes.filter { it.season > 0 }
        val pick = when (mode) {
            Monitor.ALL -> regular
            Monitor.FUTURE -> regular.filter { !aired(it, now) && it.key !in have }
            Monitor.MISSING -> regular.filter { it.key !in have }
            Monitor.FIRST -> regular.filter { it.season == (regular.minOfOrNull { e -> e.season } ?: 1) }
            Monitor.NONE -> emptyList()
        }
        return pick.map { it.key }.toSet()
    }

    /**
     * Cinemeta often lacks the air date of old episodes. One without a date has aired if a later one has:
     * it takes that episode's date. Episodes after the last dated one stay undated (not announced yet).
     */
    fun fillDates(episodes: List<Episode>): List<Episode> {
        val sorted = episodes.sortedWith(compareBy({ it.season }, { it.episode }))
        var next: Long? = null
        val out = HashMap<String, Episode>()
        for (e in sorted.asReversed()) {
            if (e.season > 0 && e.released != null) next = e.released
            out[e.key] = if (e.released == null && e.season > 0 && next != null) e.copy(released = next) else e
        }
        return sorted.map { out.getValue(it.key) }
    }

    /** Whether episodes that show up later in the list are monitored on their own. */
    fun monitorsNew(mode: Monitor) = mode == Monitor.ALL || mode == Monitor.FUTURE || mode == Monitor.MISSING

    /** The status of one episode. [active] are keys covered by a running download; [upgradable] is judged by [needsUpgrade]. */
    fun status(e: Episode, monitored: Boolean, have: Boolean, active: Boolean, upgradable: Boolean, now: Long): Status = when {
        active -> Status.DOWNLOADING
        have -> if (upgradable) Status.UPGRADABLE else Status.HAVE
        !monitored -> Status.UNMONITORED
        !aired(e, now) -> Status.UNAIRED
        else -> Status.WANTED
    }

    // --- searching -------------------------------------------------------------------------------

    /**
     * When to look again, as a delay in ms. A fresh episode is searched every [SEARCH_MS]: releases
     * usually appear within hours. A back-catalog episode (aired more than a week ago) is searched
     * every 15 minutes for the first day only, then hourly, then every six hours: nothing found in
     * a week rarely turns up in the next hour, and every search costs the phone battery and data.
     */
    fun searchDelay(now: Long, airedAt: Long?, wantedSince: Long): Long {
        if (airedAt != null && now - airedAt < 7 * DAY + GRACE_MS) return SEARCH_MS
        val waiting = now - wantedSince
        return when {
            waiting < DAY -> SEARCH_MS
            waiting < 7 * DAY -> HOUR
            else -> 6 * HOUR
        }
    }

    /**
     * Seasons worth one season-pack search instead of one search per episode: aired completely, at
     * least [minEpisodes] episodes, and not one of them in the library or downloading.
     */
    fun packSeasons(episodes: List<Episode>, monitored: Set<String>, have: Set<String>, active: Set<String>, now: Long, minEpisodes: Int = 3): List<Int> =
        episodes.filter { it.season > 0 }.groupBy { it.season }.filter { (_, eps) ->
            eps.size >= minEpisodes && eps.all { aired(it, now) && it.key in monitored && it.key !in have && it.key !in active }
        }.keys.sorted()

    /** What the user's settings (or the series' own) allow. [maxResolution] / [maxSizeGb] 0: no limit. */
    data class Rules(
        val maxResolution: Int = 1080,
        val maxSizeGb: Double = 0.0,
        /** Once a file has this resolution, nothing better is looked for. */
        val cutoff: Int = 1080,
        val minSeeders: Int = 1,
        val upgrade: Boolean = true,
        val torrentOnly: Boolean = false,
        /** Search a whole aired season as one pack first. */
        val packs: Boolean = true,
        /** A pack is taken only with at least this many seeders (and a known count): most seasons have no well-seeded pack, and then episodes are fetched one by one. */
        val packMinSeeders: Int = 10,
        val taste: StremioCore.Taste = StremioCore.Taste(),
    ) {
        val prefs get() = StremioCore.Prefs(maxResolution, maxSizeGb, torrentOnly, taste)
    }

    /** Per-series overrides of [Rules]; null follows the settings. */
    data class Override(val maxResolution: Int? = null, val cutoff: Int? = null, val upgrade: Boolean? = null) {
        fun apply(r: Rules) = r.copy(
            maxResolution = maxResolution ?: r.maxResolution, cutoff = cutoff ?: r.cutoff, upgrade = upgrade ?: r.upgrade,
        ).let { if (it.maxResolution in 1 until it.cutoff) it.copy(cutoff = it.maxResolution) else it }
    }

    /**
     * The releases that may be grabbed, best first. Nothing from a camera, nothing above the size or
     * resolution limit, nothing without seeders, nothing on the blocklist (hashes, lower case).
     * With [haveScore] only a release that is better than the file in the library qualifies.
     */
    fun acceptable(streams: List<StremioCore.Stream>, rules: Rules, blocked: Set<String>, haveScore: Int? = null, packOnly: Boolean = false): List<StremioCore.Stream> =
        StremioCore.rank(streams, rules.prefs).filter { s ->
            rules.prefs.fits(s) &&
                (if (packOnly) s.seeders != null && s.seeders >= rules.packMinSeeders else s.seeders == null || s.seeders >= rules.minSeeders) &&
                (s.infoHash == null || s.infoHash.lowercase() !in blocked) &&
                (!packOnly || s.seasonPack) &&
                // A whole-season torrent without a file index would be filed as one episode, whatever its files are.
                (packOnly || !(s.torrent && s.seasonPack && s.fileIdx == null)) &&
                (haveScore == null || s.quality.score > haveScore)
        }

    /** A file in the library below the cutoff may be replaced by a better release. */
    fun needsUpgrade(haveScore: Int?, rules: Rules): Boolean {
        if (!rules.upgrade || haveScore == null || rules.cutoff <= 0) return false
        // The cutoff is a resolution: any source at or above it is good enough.
        return haveScore < MediaNameCore.Quality(resolution = rules.cutoff).score
    }

    /** Upgrades are only worth searching soon after an episode aired: that is when better releases appear. */
    fun upgradeWindow(e: Episode, now: Long) = e.released != null && now - e.released < 14 * DAY

    /** How long an episode list stays good, given when its episodes came out: short around an episode's day, long for a show with nothing near. */
    fun checkDelay(released: List<Long>, now: Long): Long = if (released.any { it > now - 2 * DAY && it < now + DAY }) CHECK_MS else QUIET_CHECK_MS

    // --- downloads that go wrong -------------------------------------------------------------------

    enum class Verdict { OK, MISSING, STALLED, ERROR }

    /**
     * Whether a download started by the tracker has failed: its torrent is gone from a client that is
     * answering, its client gave up on it ([broken], with a disk that is fine), or nothing has moved for [stallMs].
     */
    fun verdict(now: Long, added: Long, progressAt: Long, torrentFound: Boolean, clientAnswering: Boolean, stallMs: Long, broken: Boolean = false): Verdict = when {
        !clientAnswering -> Verdict.OK
        !torrentFound -> if (now - added > 10 * 60_000L) Verdict.MISSING else Verdict.OK
        broken && now - progressAt > 10 * 60_000L -> Verdict.ERROR
        now - progressAt > stallMs -> Verdict.STALLED
        else -> Verdict.OK
    }

    // --- calendar -------------------------------------------------------------------------------

    data class CalendarEntry(val series: String, val name: String, val season: Int, val episode: Int, val title: String, val released: Long, val state: Status)

    /** Entries from [daysBack] ago to [daysAhead] ahead, earliest first. */
    fun calendar(entries: List<CalendarEntry>, now: Long, daysBack: Int, daysAhead: Int): List<CalendarEntry> =
        entries.filter { it.released >= now - daysBack * DAY && it.released <= now + daysAhead * DAY }
            .sortedWith(compareBy({ it.released }, { it.name }, { it.season }, { it.episode }))

    /** "2024-05-12" for grouping a calendar by day (UTC, as the air dates are). */
    fun day(ms: Long): String = java.time.Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate().toString()

    // --- merging ---------------------------------------------------------------------------------

    /** Episodes in [fresh] that [old] did not know: new on the list. */
    fun added(old: List<Episode>, fresh: List<Episode>): List<Episode> {
        val known = old.map { it.key }.toSet()
        return fresh.filter { it.key !in known }
    }

    /** A blocklist entry older than this is forgotten. */
    const val BLOCK_MS = 60 * DAY
}
