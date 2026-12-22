package com.aurel.home

import java.io.File

/**
 * The media folders, each one on its own: torrents run in Downloads/Movies or Downloads/Shows (the kind is
 * decided before the download starts) and, once finished and verified, are filed into Movies or Shows.
 * Defaults: AurelMedia/Downloads/Movies, AurelMedia/Downloads/Shows, AurelMedia/Movies, AurelMedia/Shows.
 * Alpine sees the same layout under /media, so Jellyfin and the torrent clients need no setting.
 */
data class MediaDirs(
    /** AurelMedia (or an older version's media folder): Alpine's /media. */
    val base: File,
    /** Other downloads (files, music, anything not a movie or a show). */
    val downloads: File,
    val downloadsMovies: File,
    val downloadsShows: File,
    val movies: File,
    val shows: File,
) {
    /** The library folder for [top] ("Movies" or "Shows"). */
    fun libTop(top: String): File = if (top == OrganizerCore.SHOWS) shows else movies

    /** A library-relative path ("Movies/Name (2020)/Name (2020).mkv") on disk. */
    fun lib(rel: String): File {
        val top = rel.substringBefore('/')
        val rest = rel.substringAfter('/', "")
        val dir = libTop(top)
        return if (rest.isEmpty()) dir else File(dir, rest)
    }

    /** Guest path → host folder, outer folders first (proot binds in this order). */
    fun guestMap(): List<Pair<String, File>> = listOf(
        MediaFoldersCore.GUEST to base,
        MediaFoldersCore.GUEST_DOWNLOADS to downloads,
        MediaFoldersCore.GUEST_DL_MOVIES to downloadsMovies,
        MediaFoldersCore.GUEST_DL_SHOWS to downloadsShows,
        MediaFoldersCore.GUEST_MOVIES to movies,
        MediaFoldersCore.GUEST_SHOWS to shows,
    )

    /** The host file for a path the clients report from inside Alpine; other paths come back as they are. */
    fun hostPath(guest: String): String {
        val hit = guestMap().filter { (g, _) -> guest == g || guest.startsWith("$g/") }.maxByOrNull { it.first.length } ?: return guest
        val rest = guest.removePrefix(hit.first).trimStart('/')
        return if (rest.isEmpty()) hit.second.path else File(hit.second, rest).path
    }

    /** The binds proot needs: only folders that are not already where their parent puts them. */
    fun binds(): List<Pair<String, String>> {
        val map = guestMap()
        return map.filterIndexed { i, (guest, host) ->
            if (i == 0) return@filterIndexed true
            val parent = map.take(i).filter { guest.startsWith(it.first + "/") }.maxByOrNull { it.first.length } ?: return@filterIndexed true
            File(parent.second, guest.removePrefix(parent.first + "/")).absoluteFile.normalize() != host.absoluteFile.normalize()
        }.map { it.second.path to it.first }
    }

    /** Where the organizer looks for finished files, with the kind each folder is for. The other-downloads folder skips the two kind folders. */
    fun scanRoots(): List<Pair<File, String?>> = listOf(downloadsMovies to "movie", downloadsShows to "series", downloads to null)

    /** Why this layout can't work, or null. */
    fun conflict(): String? = MediaFoldersCore.conflict(this)
}

object MediaFoldersCore {
    const val BASE = "AurelMedia"
    const val DOWNLOADS = "Downloads"
    const val GUEST = "/media"
    const val GUEST_DOWNLOADS = "/media/Downloads"
    const val GUEST_DL_MOVIES = "/media/Downloads/Movies"
    const val GUEST_DL_SHOWS = "/media/Downloads/Shows"
    const val GUEST_MOVIES = "/media/Movies"
    const val GUEST_SHOWS = "/media/Shows"
    /** The folder version 1.4.0 used for the library; its Movies and Shows move up into AurelMedia. */
    const val OLD_LIBRARY = "افلام ومسلسلات"

    /** The default layout under [base]; any folder the user picked replaces its default. */
    fun layout(base: File, downloads: File? = null, dlMovies: File? = null, dlShows: File? = null, movies: File? = null, shows: File? = null): MediaDirs {
        val dl = downloads ?: File(base, DOWNLOADS)
        return MediaDirs(base, dl, dlMovies ?: File(dl, OrganizerCore.MOVIES), dlShows ?: File(dl, OrganizerCore.SHOWS),
            movies ?: File(base, OrganizerCore.MOVIES), shows ?: File(base, OrganizerCore.SHOWS))
    }

    private fun norm(f: File) = f.absoluteFile.normalize().path.trimEnd('/')
    private fun within(a: File, b: File) = norm(a) == norm(b) || norm(a).startsWith(norm(b) + "/")

    /**
     * "same" when two folders are one, "library-in-downloads" when a library folder and a downloads folder
     * hold one another (the organizer would file its own library, Jellyfin would show unfinished files).
     */
    fun conflict(d: MediaDirs): String? {
        if (within(d.movies, d.shows) || within(d.shows, d.movies)) return "same"
        if (within(d.downloads, d.downloadsMovies) || within(d.downloads, d.downloadsShows)) return "same"
        if (within(d.downloadsMovies, d.downloadsShows) || within(d.downloadsShows, d.downloadsMovies)) return "same"
        for (lib in listOf(d.movies, d.shows)) for (dl in listOf(d.downloads, d.downloadsMovies, d.downloadsShows))
            if (within(lib, dl) || within(dl, lib)) return "library-in-downloads"
        return null
    }

    /** What <volume>/AurelMedia/<sub> is, for a folder offered on another volume. */
    fun onVolume(volumeRoot: File, sub: String) = File(File(volumeRoot, BASE), sub)

    /** The kind a download is, guessed from its name before it starts: "series" for an episode or a season, else "movie". */
    fun kindOf(name: String): String = if (MediaNameCore.parse(name).isSeries) "series" else "movie"

    /** The guest folder a download of [kind] goes to. */
    fun guestFor(kind: String) = if (kind == "series") GUEST_DL_SHOWS else GUEST_DL_MOVIES
}

/** Public trackers added to every torrent, so a torrent with few or dead trackers still finds peers. */
object TrackersCore {
    val DEFAULT = listOf(
        "udp://tracker.opentrackr.org:1337/announce", "udp://open.demonii.com:1337/announce",
        "udp://open.stealth.si:80/announce", "udp://exodus.desync.com:6969/announce",
        "udp://tracker.torrent.eu.org:451/announce", "udp://tracker.tiny-vps.com:6969/announce",
        "udp://explodie.org:6969/announce", "udp://tracker.dler.org:6969/announce",
        "udp://opentracker.io:6969/announce", "udp://tracker.moeking.me:6969/announce",
        "udp://open.tracker.cl:1337/announce", "udp://tracker.theoks.net:6969/announce",
        "udp://p4p.arenabg.com:1337/announce", "udp://tracker.bitsearch.to:1337/announce",
        "udp://tracker.filemail.com:6969/announce", "udp://tracker.internetwarriors.net:1337/announce",
        "udp://tracker.cyberia.is:6969/announce", "udp://tracker.openbittorrent.com:6969/announce",
        "udp://wepzone.net:6969/announce", "udp://movies.zsw.ca:6969/announce",
        "udp://retracker.lanta-net.ru:2710/announce", "udp://ipv4.tracker.harry.lu:80/announce",
        "https://tracker.tamersunion.org:443/announce", "https://tracker.gbitt.info:443/announce",
        "http://tracker.opentrackr.org:1337/announce", "http://tracker.gbitt.info:80/announce",
    )

    /** Fetched from [LIST_URL] (cached for a week); used ahead of [DEFAULT]. */
    @Volatile var fetched: List<String> = emptyList()

    const val LIST_URL = "https://raw.githubusercontent.com/ngosang/trackerslist/master/trackers_best.txt"

    private fun key(t: String) = t.trim().lowercase().trimEnd('/')

    /** The fetched list and the built-in one, without repeats, at most 60. */
    fun all(): List<String> = (fetched + DEFAULT).distinctBy(::key).take(60)

    /** Trackers from a downloaded list: one per line, udp/http/https/wss only. */
    fun parse(text: String): List<String> = text.lineSequence().map { it.trim() }
        .filter { Regex("""^(udp|https?|wss)://[A-Za-z0-9.\-]+(:\d+)?(/\S*)?$""").matches(it) }.distinctBy(::key).take(60).toList()

    /** [link] with the default trackers it lacks; anything that is not a magnet link is returned as it is. */
    fun withTrackers(link: String, extra: List<String> = all()): String {
        if (!link.startsWith("magnet:", ignoreCase = true)) return link
        val have = Regex("[?&]tr=([^&]*)").findAll(link).map { key(runCatching { java.net.URLDecoder.decode(it.groupValues[1], "UTF-8") }.getOrDefault(it.groupValues[1])) }.toSet()
        return link + extra.filter { key(it) !in have }.joinToString("") { "&tr=" + java.net.URLEncoder.encode(it, "UTF-8") }
    }

    /** aria2's bt-tracker value. */
    fun ariaList(extra: List<String> = all()) = extra.joinToString(",")

    /** qBittorrent's add_trackers value: one tracker per line. */
    fun qbitList(extra: List<String> = all()) = extra.joinToString("\n")
}
