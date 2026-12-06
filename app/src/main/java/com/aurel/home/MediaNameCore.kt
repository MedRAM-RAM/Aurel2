package com.aurel.home

import java.util.Locale

/**
 * Reads a release name ("The.Expanse.S02E05.1080p.WEB-DL.x265-GRP.mkv", "Dune Part Two (2024) [2160p]")
 * into a title, year, season, episodes and quality. Pure Kotlin: the organizer, the Discover page's
 * stream ranking and the Stremio library addon all use it, and it is unit tested.
 */
object MediaNameCore {
    val VIDEO_EXT = setOf("mkv", "mp4", "avi", "mov", "webm", "m4v", "ts", "m2ts", "wmv", "flv", "mpg", "mpeg", "3gp", "vob", "ogv")
    val SUBTITLE_EXT = setOf("srt", "ass", "ssa", "sub", "idx", "vtt", "sup")

    data class Quality(
        /** Vertical resolution (2160, 1080, 720, 576, 480), 0 when the name doesn't say. */
        val resolution: Int = 0,
        val source: String? = null,
        val codec: String? = null,
        val hdr: Boolean = false,
        val proper: Boolean = false,
    ) {
        /** Higher is better; a camera recording is always worse than anything else. */
        val score: Int get() {
            val res = when {
                resolution >= 2160 -> 400
                resolution >= 1080 -> 300
                resolution >= 720 -> 200
                resolution > 0 -> 100
                else -> 150
            }
            val src = when (source) {
                "REMUX" -> 60; "BluRay" -> 50; "WEB-DL" -> 40; "WEBRip", "WEB" -> 35
                "HDTV" -> 20; "DVD" -> 10; "CAM" -> -1000; else -> 0
            }
            return res + src + (if (hdr) 10 else 0) + (if (proper) 5 else 0)
        }

        val label: String get() = listOfNotNull(
            if (resolution >= 2160) "4K" else if (resolution > 0) "${resolution}p" else null,
            source, codec, if (hdr) "HDR" else null, if (proper) "PROPER" else null,
        ).joinToString(" ")
    }

    data class Parsed(
        val title: String,
        val year: Int? = null,
        val season: Int? = null,
        /** Episode numbers in this file: one, several for a multi-episode file, none for a season pack or a movie. */
        val episodes: List<Int> = emptyList(),
        /** "S01-S03", "Complete Series": a pack of several seasons. */
        val multiSeason: Boolean = false,
        val quality: Quality = Quality(),
    ) {
        val isEpisode get() = episodes.isNotEmpty()
        val isSeasonPack get() = episodes.isEmpty() && (season != null || multiSeason)
        val isSeries get() = isEpisode || isSeasonPack
    }

    fun extension(name: String): String = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
    fun isVideo(name: String) = extension(name) in VIDEO_EXT
    fun isSubtitle(name: String) = extension(name) in SUBTITLE_EXT

    private val LEADING_BRACKETS = Regex("""^\s*[\[【{][^\]】}]*[\]】}]\s*[-–_.]*\s*""")
    private const val TLD = "(?:com|org|net|to|tv|me|io|xyz|in|co|cc|ws|lol|mx|nz|se|li|eu|ru)"
    // "www.site.com - Name", "[ site.org ] Name", "site.to - Name"; not "Blade.Runner" (".ru" followed by a letter).
    private val WEBSITE = Regex("""(?i)^\s*\[?\s*(?:www\.[a-z0-9-]+\.$TLD(?![a-z0-9])\s*]?\s*[-–:]?\s*|[a-z0-9-]+\.$TLD(?![a-z0-9])\s*(?:]\s*[-–:]?|[-–:])\s*)""")
    private val EP_SXXEYY = Regex("""(?i)\bS(\d{1,2})[ ]?E(\d{1,3})((?:[ -]?-?E\d{1,3})*)(?:-(\d{1,3})\b)?""")
    private val EP_X = Regex("""(?i)(?<![\dx])(\d{1,2})x(\d{2,3})\b""")
    private val EP_WORDS = Regex("""(?i)\bSeason[ ]?(\d{1,2})[ ,-]*Episode[ ]?(\d{1,3})\b""")
    private val MULTI_SEASON = Regex("""(?i)\bS(\d{1,2})[ ]?-[ ]?S?(\d{1,2})\b|\bSeasons?[ ]?(\d{1,2})[ ]?(?:-|to|&)[ ]?(\d{1,2})\b|\bComplete[ ](?:Series|Collection)\b""")
    private val SEASON_ONLY = Regex("""(?i)\bS(\d{1,2})\b(?![ ]?E\d)|\bSeason[ ]?(\d{1,2})\b""")
    private val EP_ONLY = Regex("""(?i)\b(?:E|EP|Episode)[ ]?(\d{1,3})\b|[ ]-[ ](\d{1,3})(?:v\d)?(?=[ \[(]|$)""")
    private val YEAR = Regex("""(?<!\d)(19\d{2}|20\d{2})(?!\d)""")
    private val CUT = Regex("""(?i)\b(?:2160p|1080p|1080i|720p|576p|480p|4k|uhd|blu ?ray|bdrip|brrip|bdremux|remux|web ?dl|webrip|hdtv|dvdrip|hdrip|x264|x265|h ?264|h ?265|hevc|xvid|10bit|proper|repack|extended|unrated|remastered|imax|multi|dual[ ]audio)\b""")

    private val RES = Regex("""(?i)\b(2160p|4k|uhd|1080p|1080i|720p|576p|480p)\b""")
    private val SRC_REMUX = Regex("""(?i)\b(?:bd)?remux\b""")
    private val SRC_BLURAY = Regex("""(?i)\b(?:blu ?ray|bdrip|brrip|bd25|bd50)\b""")
    private val SRC_WEBDL = Regex("""(?i)\bweb ?-?dl\b|\bwebdl\b""")
    private val SRC_WEBRIP = Regex("""(?i)\bweb ?-?rip\b""")
    private val SRC_WEB = Regex("""(?i)\bweb\b""")
    private val SRC_HDTV = Regex("""(?i)\b(?:hdtv|pdtv|dsr)\b""")
    private val SRC_DVD = Regex("""(?i)\b(?:dvdrip|dvd|dvd5|dvd9)\b""")
    private val SRC_CAM = Regex("""(?i)\b(?:cam|camrip|hdcam|telesync|hdts|tsrip|telecine|hdtc)\b""")
    private val CODEC_265 = Regex("""(?i)\b(?:x265|h ?265|hevc)\b""")
    private val CODEC_264 = Regex("""(?i)\b(?:x264|h ?264|avc)\b""")
    private val CODEC_AV1 = Regex("""(?i)\bav1\b""")
    private val HDR = Regex("""(?i)\b(?:hdr|hdr10|hdr10plus|dv|dovi|dolby ?vision)\b""")
    private val PROPER = Regex("""(?i)\b(?:proper|repack)\b""")

    /** Spaces for dots and underscores, so word boundaries work on scene names. */
    fun spaced(name: String): String =
        name.replace(Regex("""(?<=\d)\.(?=\d\b)"""), "#") // keep "5.1" and "H.264" from splitting oddly
            .replace('.', ' ').replace('_', ' ').replace('#', '.')
            .replace(Regex("""\s+"""), " ").trim()

    fun quality(text: String): Quality {
        val s = spaced(text).replace("H.264", "H264", ignoreCase = true).replace("H.265", "H265", ignoreCase = true)
        val res = RES.find(s)?.value?.lowercase(Locale.ROOT)?.let {
            when { it == "4k" || it == "uhd" || it == "2160p" -> 2160; else -> it.filter(Char::isDigit).toInt() }
        } ?: 0
        val source = when {
            SRC_CAM.containsMatchIn(s) -> "CAM"
            SRC_REMUX.containsMatchIn(s) -> "REMUX"
            SRC_BLURAY.containsMatchIn(s) -> "BluRay"
            SRC_WEBDL.containsMatchIn(s) -> "WEB-DL"
            SRC_WEBRIP.containsMatchIn(s) -> "WEBRip"
            SRC_HDTV.containsMatchIn(s) -> "HDTV"
            SRC_DVD.containsMatchIn(s) -> "DVD"
            SRC_WEB.containsMatchIn(s) -> "WEB"
            else -> null
        }
        val codec = when {
            CODEC_265.containsMatchIn(s) -> "x265"
            CODEC_AV1.containsMatchIn(s) -> "AV1"
            CODEC_264.containsMatchIn(s) -> "x264"
            else -> null
        }
        return Quality(res, source, codec, HDR.containsMatchIn(s), PROPER.containsMatchIn(s))
    }

    /**
     * Parses a file name, using the folder it came in ("Show.S02.1080p") for whatever the file name
     * leaves out: release groups often name the episodes of a season pack "E01.mkv" or "01 - Pilot.mkv".
     */
    fun parse(fileName: String, parentName: String? = null): Parsed {
        val own = parseOne(fileName)
        val parent = parentName?.takeIf { it.isNotBlank() }?.let(::parseOne) ?: return own
        val ownGeneric = own.title.isEmpty() || GENERIC.matches(own.title)
        var title = if (ownGeneric) parent.title else own.title
        var year = own.year ?: parent.year?.takeIf { ownGeneric || normalize(own.title) == normalize(parent.title) }
        var season = own.season ?: parent.season
        var episodes = own.episodes
        // "01 - Pilot.mkv" inside "Show Season 1": the leading number is the episode.
        if (episodes.isEmpty() && parent.isSeasonPack) {
            Regex("""^\s*(\d{1,3})(?:\s*[-.\s]|$)""").find(spaced(stripExt(fileName)))?.let { m ->
                episodes = listOf(m.groupValues[1].toInt())
                if (ownGeneric || own.title.isEmpty() || own.title.trim().startsWith(m.groupValues[1])) title = parent.title
            }
        }
        if (title.isEmpty()) title = parent.title
        if (year == null && normalize(title) == normalize(parent.title)) year = parent.year
        val q = if (own.quality == Quality()) parent.quality else own.quality
        return Parsed(title, year, season, episodes, own.multiSeason || (parent.multiSeason && episodes.isEmpty()), q)
    }

    private val GENERIC = Regex("""(?i)(?:movie|film|video|main|feature|title ?\d*|vts \d+ \d+|e?\d{1,3}|episode ?\d{1,3}|ep ?\d{1,3})""")

    private fun stripExt(name: String): String {
        val ext = extension(name)
        return if (ext in VIDEO_EXT || ext in SUBTITLE_EXT) name.dropLast(ext.length + 1) else name
    }

    private fun parseOne(raw: String): Parsed {
        var s = stripExt(raw)
        repeat(3) { s = s.replace(WEBSITE, "") }
        repeat(3) {
            val m = LEADING_BRACKETS.find(s)
            // A leading "[2010]" or "(2010)" is part of the name, not a release group.
            if (m != null && !YEAR.matches(m.value.trim().trim('[', ']', '(', ')', '{', '}', '【', '】').trim())) s = s.substring(m.range.last + 1)
        }
        s = spaced(s)
        val q = quality(s)

        var season: Int? = null
        var episodes = emptyList<Int>()
        var multi = false
        var cut = s.length
        val ep = EP_SXXEYY.find(s)
        if (ep != null) {
            season = ep.groupValues[1].toInt()
            val first = ep.groupValues[2].toInt()
            val more = Regex("""\d{1,3}""").findAll(ep.groupValues[3]).map { it.value.toInt() }.toList()
            val rangeEnd = ep.groupValues[4].takeIf { it.isNotEmpty() }?.toInt()
            val last = rangeEnd ?: more.lastOrNull()
            episodes = if (last != null && last > first && last - first < 30 && (rangeEnd != null || ep.groupValues[3].contains('-'))) (first..last).toList()
                else (listOf(first) + more).distinct()
            cut = ep.range.first
        } else {
            val words = EP_WORDS.find(s)
            val x = EP_X.find(s)
            val m = words ?: x
            if (m != null) {
                season = m.groupValues[1].toInt(); episodes = listOf(m.groupValues[2].toInt()); cut = m.range.first
            } else {
                val ms = MULTI_SEASON.find(s)
                if (ms != null) {
                    multi = true
                    season = (ms.groupValues[1].ifEmpty { ms.groupValues[3] }).toIntOrNull()
                    cut = ms.range.first
                } else {
                    val so = SEASON_ONLY.find(s)
                    if (so != null) {
                        season = (so.groupValues[1].ifEmpty { so.groupValues[2] }).toInt(); cut = so.range.first
                    } else {
                        EP_ONLY.find(s)?.takeIf { it.range.first > 0 || it.groupValues[1].isNotEmpty() }?.let { e ->
                            episodes = listOf((e.groupValues[1].ifEmpty { e.groupValues[2] }).toInt()); cut = e.range.first
                        }
                    }
                }
            }
        }

        val tech = CUT.find(s)?.range?.first ?: s.length
        val before = minOf(cut, tech)
        // The year: the last one before the episode marker and the technical words, but not the
        // very first word ("1917", "2012" are titles) unless nothing else could be the title.
        val years = YEAR.findAll(s).filter { it.range.first <= before }.toList()
        val yearMatch = years.lastOrNull { it.range.first > 0 }
        var year = yearMatch?.value?.toInt()
        var titleEnd = before
        if (yearMatch != null && yearMatch.range.first < titleEnd) titleEnd = yearMatch.range.first
        var title = cleanTitle(s.substring(0, titleEnd))
        if (title.isEmpty() && yearMatch != null && titleEnd == yearMatch.range.first && years.size == 1 && yearMatch.range.first == 0) {
            title = yearMatch.value; year = null
        }
        if (title.isEmpty() && years.isNotEmpty() && years.first().range.first == 0 && yearMatch == null) title = years.first().value
        return Parsed(title, year, season, episodes, multi, q)
    }

    private fun cleanTitle(t: String): String {
        var s = t.replace(Regex("""[\[\](){}]"""), " ").replace(Regex("""\s+"""), " ").trim()
        s = s.trim('-', '–', ' ', ',', ':', '+', '~')
        if (s.isNotEmpty() && s == s.lowercase(Locale.ROOT)) {
            s = s.split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.titlecase(Locale.ROOT) } }
        }
        return s
    }

    /** For comparing titles: lower case, no accents or punctuation, "&" as "and", no leading article. */
    fun normalize(title: String): String {
        val n = java.text.Normalizer.normalize(title, java.text.Normalizer.Form.NFD).replace(Regex("""\p{M}+"""), "")
        return n.lowercase(Locale.ROOT).replace("&", " and ").replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()
            .removePrefix("the ").replace(" ", "")
    }
}
