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

        companion object {
            /** The resolution a recorded [score] stands for; "" when the release didn't say. */
            fun labelOf(score: Int) = when { score < 0 -> "CAM"; score >= 400 -> "4K"; score >= 300 -> "1080p"; score >= 200 -> "720p"; score < 150 -> "SD"; else -> "" }
        }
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
        /** "2024-05-12" for a daily show named by its air date. */
        val date: String? = null,
        /** Anime absolute numbers ("[Group] Show - 123"): used when the name has no season. */
        val absolute: List<Int> = emptyList(),
        val releaseGroup: String? = null,
        /** Spoken languages named in the release ("french", "multi"), lower case. */
        val languages: List<String> = emptyList(),
        /** "Director's Cut", "Extended", "Special Edition". */
        val edition: String? = null,
        /** Disc number of a movie split over files ("CD1" = 1). */
        val part: Int? = null,
    ) {
        val isEpisode get() = episodes.isNotEmpty() || date != null || absolute.isNotEmpty()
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

    // Episode markers, from the most to the least certain.
    private val SXXEYY = Regex("""(?i)(?<![a-z\d])S(\d{1,4})[ ]?(?:[-x][ ]?)?E(?:p(?:isode)?)?[ ]?(\d{1,5})(?!\d)""")
    private val NEXT_EP = Regex("""(?i)([ ]*[-–][ ]*|[ ]*)(?:S(\d{1,4})[ ]?)?(E(?:p)?)?[ ]?(\d{1,5})(?![\d]|[ ]?(?:p|i|x\d|mb|gb|bit|fps)\b|\.\d)""")
    private val X_EP = Regex("""(?i)(?<![\w])\[?(\d{1,2})x(\d{1,3})(?!\d)""")
    private val NEXT_X = Regex("""(?i)(?:x(\d{1,3})|[ ]*[-–][ ]*(\d{1,2})x(\d{1,3})|[ ]*[-–][ ]*x(\d{1,3})|[-–](\d{1,3})|[ ]+(\d{1,2})x(\d{1,3})|[ ](\d{2})(?=[ ]-[ ]|[ ]?$))(?![\dpi])""")
    private const val SEASON_WORD = "(?:season|saison|stagione|temporada|staffel|sezon|s[eé]rie)"
    private val EP_WORDS = Regex("""(?i)\b$SEASON_WORD[ ]?(\d{1,2})[ ,-]*(?:Episode|Episodio|Episodi|Épisode|Ep)[ ]?(\d{1,3})\b""")
    private val MULTI_SEASON = Regex("""(?i)\bS(\d{1,2})(?:[ ]?-[ ]?S|-)(\d{1,2})\b|\b$SEASON_WORD[s]?[ ]?(\d{1,2})[ ]?(?:-|to|&)[ ]?(\d{1,2})\b|\bComplete[ ](?:Series|Collection)\b""")
    private val SEASON_ONLY = Regex("""(?i)(?<![a-z\d])S[ ]?(\d{1,4})\b(?![ ]?E\d)|\b$SEASON_WORD[ ]?(\d{1,2})\b""")
    private val EP_ONLY = Regex("""(?i)(?<![a-z\d])(?:E|EP|Episode|Episodio)[ ]?(\d{1,5})(?!\d)""")
    private val ABS_DASH = Regex("""[ ]-[ ](\d{1,4})(?:v\d)?(?=[ \[(]|[ ]-[ ]|$)""")
    private val DATE_YMD = Regex("""(?<!\d)(19[5-9]\d|20\d{2})[ -](\d{1,2})[ -](\d{1,2})(?!\d)""")
    private val DATE_DMY = Regex("""(?<!\d)(\d{1,2})[ -](\d{1,2})[ -](19[5-9]\d|20\d{2})(?!\d)""")
    private val COMPACT = Regex("""(?<![\d.\w-])(\d{3,4})(?![\d\w])""")
    private val YEAR = Regex("""(?<!\d)(19\d{2}|20\d{2})(?![\dxX]|[ ]?[pi]\b)""")

    /** Technical words that end a title for certain. */
    private val CUT = Regex("""(?i)\b(?:2160p|1080p|1080i|720p|576p|480p|4k|uhd|\d{3,4}[x*]\d{3,4}|blu ?ray|bdrip|brrip|bdremux|bd ?(?:rip|25|50)?(?=[ ]\d{3,4}p)|remux|web ?-?dl|webrip|hdtv|hd ?tv|pdtv|sdtv|dsr|dvdrip|dvdscr|dvdr|dvdivx|divx|tvrip|tvriphd|hdrip|hddvd|hd ?dvd|x264|x265|h ?264|h ?265|hevc|xvid|av1|10 ?bits?|8 ?bits?|proper|repack|readnfo|nfofix|internal|multi|dual[ ]audio|flac|dts|ac3d?|aac|bd ?mux|br ?mux|bdripmux|brripmux|hdlight|convert|dd ?5 ?1|ddp|truehd|atmos|mpeg2|complete[ ]bluray|bluray)\b""")

    /** Words that are information, not title, but only when they sit right next to the technical words or the year. */
    private const val LANG = "(?:french|truefrench|vostfr|vff|vfq|vfi|vf|german|spanish|latino|castellano|italian|russian|japanese|korean|hindi|arabic|swedish|dutch|polish|turkish|portuguese|multi|dubbed|subbed|dual|dl|nlsubs|swesub|eng|fr|de|es|it|ru)"
    private const val EDITION = "(?:(?:director'?s?|extended|theatrical|ultimate|special|collector'?s?|criterion|unrated|uncut|remastered|anniversary|limited|imax|redux|deluxe)[ ](?:cut|edition|version)|extended|unrated|uncut|remastered|theatrical|imax|redux|limited|(?:edition|collector|criterion)(?=[ ]|$))"
    private val TAIL_WEAK = Regex("""(?i)(?:[ ]+(?:$EDITION|$LANG|dc|3d|h?sbs|h?ou|cd[ ]?\d(?:[ ]?of[ ]?\d)?|disc[ ]?\d|complete|stv|ntsc|pal|bd))+[ ]*$""")
    private val EDITION_FIND = Regex("""(?i)\b$EDITION""")
    private val LANG_FIND = Regex("""(?i)(?<![a-z])(french|truefrench|vostfr|vff|vfq|german|spanish|latino|castellano|italian|russian|japanese|korean|hindi|arabic|multi)(?![a-z])""")
    private val PART = Regex("""(?i)\b(?:cd|disc|disk)[ ]?(\d)(?:[ ]?of[ ]?\d)?\b""")
    private val GROUP_END = Regex("""-[ ]?([A-Za-z0-9@!]{2,16})[ ]*(?:\[[^\]]*])?[ ]*$""")

    private val RES = Regex("""(?i)\b(2160p|4k|uhd|1080p|1080i|720p|576p|480p)\b|\b\d{3,4}[x*](2160|1080|720|576|480)\b""")
    private val SRC_REMUX = Regex("""(?i)\b(?:bd)?remux\b""")
    private val SRC_BLURAY = Regex("""(?i)\b(?:blu ?ray|bdrip|brrip|bd25|bd50|bd)\b""")
    private val SRC_WEBDL = Regex("""(?i)\bweb ?-?dl\b|\bwebdl\b""")
    private val SRC_WEBRIP = Regex("""(?i)\bweb ?-?rip\b""")
    private val SRC_WEB = Regex("""(?i)\bweb\b""")
    private val SRC_HDTV = Regex("""(?i)\b(?:hd ?tv|pdtv|sdtv|dsr|tvrip(?:hd)?)\b""")
    private val SRC_DVD = Regex("""(?i)\b(?:dvdrip|dvd|dvd5|dvd9|dvdr|dvdscr|hddvd|hd ?dvd)\b""")
    private val SRC_CAM = Regex("""(?i)\b(?:cam|camrip|hdcam|telesync|hdts|tsrip|telecine|hdtc)\b""")
    private val CODEC_265 = Regex("""(?i)\b(?:x265|h ?265|hevc)\b""")
    private val CODEC_264 = Regex("""(?i)\b(?:x264|h ?264|avc)\b""")
    private val CODEC_AV1 = Regex("""(?i)\bav1\b""")
    private val HDR = Regex("""(?i)\b(?:hdr|hdr10|hdr10plus|dv|dovi|dolby ?vision)\b""")
    private val PROPER = Regex("""(?i)\b(?:proper|repack)\b""")
    private val TV_SOURCE = Regex("""(?i)\b(?:hd ?tv|pdtv|sdtv|dsr|tvrip(?:hd)?|web ?-?dl|webrip|web|dvdrip|xvid|x264|h ?264|480p|720p|1080p|bdrip|brrip)\b""")

    /** Spaces for dots and underscores, so word boundaries work on scene names. */
    fun spaced(name: String): String =
        name.replace(Regex("""(?<=\d)\.(?=\d\b)"""), "#") // keep "5.1" and "H.264" from splitting oddly
            .replace('.', ' ').replace('_', ' ').replace('#', '.')
            .replace(Regex("""\s+"""), " ").trim()

    fun quality(text: String): Quality {
        val s = spaced(text).replace("H.264", "H264", ignoreCase = true).replace("H.265", "H265", ignoreCase = true)
        val res = RES.find(s)?.let { m ->
            val v = m.value.lowercase(Locale.ROOT)
            when {
                v == "4k" || v == "uhd" || v == "2160p" -> 2160
                m.groupValues[2].isNotEmpty() -> m.groupValues[2].toInt()
                else -> v.filter(Char::isDigit).toInt()
            }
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

    /** A folder that only says what kind of things it holds, never what one of them is called. */
    private val CONTAINER = Regex("""(?i)(?:movies?|films?|tv|tv ?shows?|shows?|series|videos?|downloads?|media|torrents?|complete|anime|library|share|mnt|storage|sdcard|emulated|0)""")
    private val GENERIC = Regex("""(?i)(?:movie|film|video|main|feature|title ?\d*|vts \d+ \d+|[\d ]+|e?\d{1,3}|episode ?\d{1,3}|ep ?\d{1,3}|video ts)""")

    /**
     * Parses a file name, using the folders it sits in ("Show.S02.1080p", then "Show") for whatever the
     * file name leaves out: release groups often name the episodes of a season pack "E01.mkv" or
     * "01 - Pilot.mkv", and a movie may be called "wthd-cab.avi" in a folder with the real name.
     */
    fun parse(fileName: String, parentName: String? = null, grandparentName: String? = null): Parsed {
        val own = parseOne(fileName)
        val parent = parentName?.takeIf { it.isNotBlank() }?.let(::parseOne)
        val grand = grandparentName?.takeIf { it.isNotBlank() }?.let(::parseOne)
        if (parent == null) return own
        fun usable(p: Parsed?) = p != null && p.title.isNotEmpty() && !CONTAINER.matches(p.title)
        val informative = { p: Parsed? -> p != null && (p.year != null || p.quality != Quality() || p.isSeries) }
        // A one-word scene abbreviation ("wthd-cab", "arw-repack-greenberg"): the folder has the real name.
        val abbreviation = own.year == null && own.quality == Quality() && !own.isSeries && own.title.isNotEmpty() &&
            !own.title.contains(' ') && (own.title.length > 5 || own.title.contains('-')) && usable(parent) && informative(parent) &&
            normalize(parent!!.title) != normalize(own.title)
        val ownGeneric = own.title.isEmpty() || GENERIC.matches(own.title) || abbreviation ||
            (own.isSeries && own.title.length <= 1)
        val source = if (ownGeneric) listOf(parent, grand).firstOrNull(::usable) else null
        var title = if (ownGeneric) source?.title ?: own.title else own.title
        var year = own.year ?: (source ?: parent.takeIf { normalize(own.title) == normalize(it.title) })?.year
        var season = own.season ?: parent.season ?: (if (parent.title.isEmpty()) null else null) ?: grand?.season?.takeIf { parent.title.isEmpty() }
        var episodes = own.episodes
        // "01 - Pilot.mkv" inside "Show Season 1": the leading number is the episode.
        if (episodes.isEmpty() && own.date == null && (parent.isSeasonPack || (parent.season != null && parent.title.isEmpty()))) {
            Regex("""^\s*(\d{1,3})(?:\s*[-.\s]|$)""").find(spaced(stripExt(fileName)))?.let { m ->
                episodes = listOf(m.groupValues[1].toInt())
                if (ownGeneric || own.title.isEmpty() || own.title.trim().startsWith(m.groupValues[1])) title = listOf(parent, grand).firstOrNull(::usable)?.title ?: parent.title
            }
        }
        if (title.isEmpty()) title = listOf(parent, grand).firstOrNull(::usable)?.title ?: parent.title
        // An obfuscated file ("161219_06.mkv") inside the release's own folder takes its season and episodes.
        if (episodes.isEmpty() && ownGeneric && parent.episodes.isNotEmpty()) { episodes = parent.episodes; if (season == null) season = parent.season }
        if (year == null && normalize(title) == normalize(parent.title)) year = parent.year
        val q = if (own.quality == Quality()) parent.quality else own.quality
        return own.copy(title = title, year = year, season = season, episodes = episodes, multiSeason = own.multiSeason || (parent.multiSeason && episodes.isEmpty()), quality = q,
            languages = own.languages.ifEmpty { parent.languages }, edition = own.edition ?: parent.edition)
    }

    private fun stripExt(name: String): String {
        val ext = extension(name)
        return if (ext in VIDEO_EXT || ext in SUBTITLE_EXT || ext in setOf("nfo", "torrent", "txt")) name.dropLast(ext.length + 1) else name
    }

    private class Marker(val start: Int, val end: Int, val season: Int? = null, val episodes: List<Int> = emptyList(),
                         val multi: Boolean = false, val date: String? = null, val absolute: Boolean = false)

    /** 3 → [3], "1" + "-" + "4" → 1..4 when close together, otherwise just the new number. */
    private fun addEpisode(list: MutableList<Int>, n: Int, range: Boolean) {
        val last = list.lastOrNull()
        if (range && last != null && n > last && n - last < 40) for (k in last + 1..n) list += k
        else if (n !in list) list += n
    }

    private fun sxxeyy(s: String): Marker? {
        val m = SXXEYY.find(s) ?: return null
        val season = m.groupValues[1].toInt()
        val eps = mutableListOf(m.groupValues[2].toInt())
        var end = m.range.last + 1
        while (true) {
            val n = NEXT_EP.toPattern().matcher(s).region(end, s.length)
            if (!n.lookingAt()) break
            val dash = n.group(1)!!.contains('-') || n.group(1)!!.contains('–')
            val sNum = n.group(2); val e = n.group(3) != null
            val num = n.group(4)!!.toInt()
            // "-04" after an episode, "E02", or "S03E02" of the same season continue it; a bare number does not.
            val glued = n.group(1)!!.none { it == ' ' }
            val ok = (sNum != null && e && sNum.toInt() == season) || (sNum == null && (e || (dash && glued && num < 1000)))
            if (!ok) break
            addEpisode(eps, num, dash && sNum == null)
            end = n.end()
        }
        return Marker(m.range.first, end, season, eps)
    }

    private fun xep(s: String): Marker? {
        val m = X_EP.find(s) ?: return null
        val season = m.groupValues[1].toInt()
        val eps = mutableListOf(m.groupValues[2].toInt())
        var end = m.range.last + 1
        if (end < s.length && s[end] == ']') end++
        while (true) {
            val n = NEXT_X.toPattern().matcher(s).region(end, s.length)
            if (!n.lookingAt()) break
            val g = (0..8).map { n.group(it) }
            when {
                g[1] != null -> addEpisode(eps, g[1]!!.toInt(), false)
                g[2] != null -> { if (g[2]!!.toInt() != season) break; addEpisode(eps, g[3]!!.toInt(), false) }
                g[4] != null -> addEpisode(eps, g[4]!!.toInt(), false)
                g[5] != null -> addEpisode(eps, g[5]!!.toInt(), true)
                g[6] != null -> { if (g[6]!!.toInt() != season) break; addEpisode(eps, g[7]!!.toInt(), false) }
                g[8] != null -> { if (g[8]!!.toInt() != eps.last() + 1) break; addEpisode(eps, g[8]!!.toInt(), false) }
            }
            end = n.end()
        }
        return Marker(m.range.first, end, season, eps)
    }

    private fun dateMarker(s: String): Marker? {
        DATE_YMD.find(s)?.let { m ->
            val y = m.groupValues[1].toInt(); var a = m.groupValues[2].toInt(); var b = m.groupValues[3].toInt()
            if (a > 12 && b <= 12) { val t = a; a = b; b = t } // "2012.16.02" is year, day, month
            if (a in 1..12 && b in 1..31) return Marker(m.range.first, m.range.last + 1, null, emptyList(), date = String.format(Locale.ROOT, "%04d-%02d-%02d", y, a, b))
        }
        DATE_DMY.find(s)?.let { m ->
            var d = m.groupValues[1].toInt(); var mo = m.groupValues[2].toInt(); val y = m.groupValues[3].toInt()
            if (mo > 12 && d <= 12) { val t = d; d = mo; mo = t }
            if (mo in 1..12 && d in 1..31) return Marker(m.range.first, m.range.last + 1, null, emptyList(), date = String.format(Locale.ROOT, "%04d-%02d-%02d", y, mo, d))
        }
        return null
    }

    /** "Show.103.720p.HDTV": 1x03; "Show.1013": 10x13; "Show.101.102": 1x01-02. Only for names that look like TV. */
    private fun compact(s: String, tech: Int): Marker? {
        val found = COMPACT.findAll(s).toList()
        for ((i, m) in found.withIndex()) {
            if (m.range.first == 0) continue
            val text = m.value
            val n = text.toInt()
            if (text.length == 4 && n in 1900..2099) continue
            if (text.length == 4 && (n % 100 == 0 || n / 100 > 40)) continue
            val season = n / 100; val ep = n % 100
            if (season == 0 || ep == 0) continue
            val tail = s.substring(m.range.last + 1)
            val after = YEAR.containsMatchIn(tail) || Regex("""(?i)\b(?:19|20)\d{2}\b""").containsMatchIn(tail)
            if (after) continue
            val atEnd = tail.isBlank() || CUT.find(tail)?.range?.first?.let { tail.substring(0, it).isBlank() } == true ||
                tail.trimStart().startsWith("[") || TV_SOURCE.containsMatchIn(tail)
            val prev = s.substring(0, m.range.first).trimEnd()
            if (prev.isEmpty() || prev.endsWith(" H") || prev.endsWith(" x") || prev.endsWith(" DD") || prev.endsWith(" AAC") || !atEnd || !(TV_SOURCE.containsMatchIn(s) || tail.isBlank())) continue
            val eps = mutableListOf(ep)
            var end = m.range.last + 1
            // "101.102": a second number of the same season.
            for (m2 in found.drop(i + 1)) {
                val n2 = m2.value.toIntOrNull() ?: break
                if (m2.range.first != end + 1 || n2 / 100 != season || m2.value.length != text.length) break
                eps += n2 % 100; end = m2.range.last + 1
            }
            return Marker(m.range.first, end, season, eps)
        }
        return null
    }

    private fun findMarker(s: String, group: Boolean, tech: Int): Marker? {
        sxxeyy(s)?.let { return it }
        xep(s)?.let { return it }
        EP_WORDS.find(s)?.let { w ->
            val eps = mutableListOf(w.groupValues[2].toInt()); var end = w.range.last + 1
            while (true) {
                val n = NEXT_EP.toPattern().matcher(s).region(end, s.length)
                if (!n.lookingAt() || n.group(2) != null || n.group(3) != null || !n.group(1)!!.contains('-')) break
                addEpisode(eps, n.group(4)!!.toInt(), true); end = n.end()
            }
            return Marker(w.range.first, end, w.groupValues[1].toInt(), eps)
        }
        dateMarker(s)?.let { return it }
        MULTI_SEASON.find(s)?.let { ms ->
            return Marker(ms.range.first, ms.range.last + 1, (ms.groupValues[1].ifEmpty { ms.groupValues[3] }).toIntOrNull(), emptyList(), multi = true)
        }
        SEASON_ONLY.find(s)?.let { so ->
            val season = (so.groupValues[1].ifEmpty { so.groupValues[2] }).toInt()
            // "[Group] Show S2 - 07 [720p]": the number after the season is the episode.
            val m = Regex("""[ ]*-[ ]*(\d{1,3})(?:v\d)?(?=[ \[(]|$)""").toPattern().matcher(s).region(so.range.last + 1, s.length)
            val ep = if (m.lookingAt()) m.group(1)!!.toInt() else null
            return Marker(so.range.first, if (ep != null) m.end() else so.range.last + 1, season, listOfNotNull(ep))
        }
        EP_ONLY.find(s)?.let { e -> return Marker(e.range.first, e.range.last + 1, null, listOf(e.groupValues[1].toInt()), absolute = true) }
        // Anime: "Show - 031 - Name", "[Group] Show 07 [720p]": the number is the absolute episode.
        ABS_DASH.find(s)?.let { a ->
            val n = a.groupValues[1].toInt()
            if (!(a.groupValues[1].length == 4 && n in 1900..2099)) return Marker(a.range.first, a.range.last + 1, null, listOf(n), absolute = true)
        }
        if (group) {
            val stop = listOf(s.indexOf('['), s.indexOf('('), tech).filter { it >= 0 }.minOrNull() ?: s.length
            Regex("""(?<=\s)(\d{1,4})(?:v\d)?\s*$""").find(s.substring(0, stop).trimEnd())?.let { m ->
                val n = m.groupValues[1].toInt()
                if (!(m.groupValues[1].length == 4 && n in 1900..2099) && m.range.first > 0) return Marker(m.range.first, m.range.last + 1, null, listOf(n), absolute = true)
            }
        }
        compact(s, tech)?.let { return it }
        return null
    }

    private fun parseOne(raw: String): Parsed {
        var s = stripExt(raw)
        repeat(3) { s = s.replace(WEBSITE, "") }
        var group: String? = null
        repeat(3) {
            val m = LEADING_BRACKETS.find(s)
            // A leading "[2010]" or "(2010)" is part of the name, not a release group.
            val inner = m?.value?.trim()?.trim('[', ']', '(', ')', '{', '}', '【', '】', '-', '–', '_', '.', ' ')
            if (m != null && inner != null && !YEAR.matches(inner)) { if (group == null) group = inner.ifEmpty { null }; s = s.substring(m.range.last + 1) }
        }
        // "09.03.08.The.Doors": a leading dd.mm.yy date is not the name.
        s = s.replace(Regex("""^\d{2}[._ ]\d{2}[._ ]\d{2}[._ ](?=\D)"""), "")
        s = s.replace(Regex("""[\[(][0-9A-Fa-f]{8}[\])]"""), "")
        s = spaced(s).replace(Regex("""\[[ ]*]"""), "").trim()
        val q = quality(s)
        val tech = CUT.find(s)?.range?.first ?: s.length

        val mk = findMarker(s, group != null, tech)
        var cut = mk?.start ?: s.length
        // "2011.01.10 - A Late Talk Show- HD TV": a date in front names no show; the show follows it.
        val dateFirst = mk?.date != null && mk.start == 0
        val titleStart = if (dateFirst) mk!!.end else 0
        val before = minOf(cut, tech).let { if (dateFirst) tech else it }

        // The year: the last one before the episode marker and the technical words, but not the very
        // first word ("1917", "2012" are titles) unless nothing else could be the title.
        val years = YEAR.findAll(s).filter { it.range.first <= before && it.range.first >= titleStart && (mk == null || it.range.first < mk.start || it.range.first >= mk.end) }.toList()
        val yearMatch = years.lastOrNull { it.range.first > titleStart }
        var year = yearMatch?.value?.toInt()
        var titleEnd = before
        if (yearMatch != null && yearMatch.range.first < titleEnd) titleEnd = yearMatch.range.first
        var titleText = s.substring(titleStart.coerceAtMost(titleEnd), titleEnd)
        // Languages, editions and "3D" right in front of the year or the technical words are not the title.
        titleText = TAIL_WEAK.replace(titleText.trimEnd(' ', '(', '[', '{', '-', '–'), "")
        var title = cleanTitle(titleText, dropParens = mk == null)
        if (title.isEmpty() && yearMatch != null && years.size == 1 && yearMatch.range.first == titleStart) { title = yearMatch.value; year = null }
        if (title.isEmpty() && years.isNotEmpty() && years.first().range.first == titleStart && yearMatch == null) title = years.first().value
        if (mk != null && title.isEmpty() && year != null && titleStart == 0 && years.size == 1 && years[0].range.first == 0) { title = years[0].value; year = null }

        val abs = if (mk != null && (mk.absolute || (mk.season == null && mk.date == null))) mk.episodes else emptyList()
        val rest = s.substring(minOf(tech, s.length))
        val relGroup = group ?: GROUP_END.find(if (tech < s.length) rest else "")?.groupValues?.get(1)
        val langs = LANG_FIND.findAll(s).map { it.value.lowercase(Locale.ROOT) }.distinct().toList()
        val edition = EDITION_FIND.find(s)?.value?.let { it.trim().split(' ').joinToString(" ") { w -> w.replaceFirstChar { c -> c.titlecase(Locale.ROOT) } } }
        val part = if (mk == null) PART.find(s)?.groupValues?.get(1)?.toInt() else null
        return Parsed(title, year, mk?.season, mk?.episodes.orEmpty(), mk?.multi == true, q, mk?.date, abs, relGroup, languages = langs, edition = edition, part = part)
    }

    private fun cleanTitle(t: String, dropParens: Boolean = false): String {
        var x = t
        // A movie's "(Alternative Title)" in brackets after the real one is not part of the name.
        if (dropParens) {
            val without = x.replace(Regex("""\s*\([^)]*\)"""), "").trim()
            if (without.isNotEmpty()) x = without
        }
        var s = x.replace(Regex("""[\[\](){}]"""), " ").replace(Regex("""\s+"""), " ").trim()
        s = s.trim('-', '–', ' ', ',', ':', '+', '~', '/', '!').let { if (x.trimEnd().endsWith('!')) it + "!" else it }.trim()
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
