package com.aurel.home

import java.util.Locale

/**
 * Decides where each finished download goes in the library, in the layout Jellyfin reads best:
 *
 *     Movies/Dune Part Two (2024) [imdbid-tt15239678]/Dune Part Two (2024).mkv
 *     Movies/Dune Part Two (2024) [imdbid-tt15239678]/Dune Part Two (2024).ara.srt
 *     Movies/Dune Part Two (2024) [imdbid-tt15239678]/featurettes/Making of.mkv
 *     Shows/The Expanse (2015) [imdbid-tt3230854]/Season 02/The Expanse S02E05.mkv
 *
 * The [imdbid-…] tag makes Jellyfin match the exact title instead of guessing from the name. A download
 * started from the Discover page carries its IMDb id, title, year and episode, so nothing is guessed;
 * anything else is read from its name and, when the name is not enough, waits for the user.
 * Pure Kotlin: [Organizer] lists the files and moves them.
 */
object OrganizerCore {
    data class Identity(
        val type: String,
        val name: String,
        val year: Int? = null,
        val imdb: String? = null,
        val season: Int? = null,
        val episodes: List<Int> = emptyList(),
    ) {
        val series get() = type == "series"
    }

    /** One video file in the downloads folder. [path] is relative to it, with "/" separators. */
    data class Candidate(
        val path: String,
        val size: Long,
        /** From the Discover page: what was asked for. Episodes may be empty (a season or a whole series). */
        val request: Identity? = null,
        /** Confirmed online (Cinemeta) for an untracked file. */
        val lookup: Identity? = null,
        /** The kind of download folder it was found in ("movie" or "series"), decided before it downloaded; null for other downloads. */
        val hint: String? = null,
    ) {
        val name get() = path.substringAfterLast('/')
        val dir get() = path.substringBeforeLast('/', "")
        val parentName get() = dir.substringAfterLast('/').ifEmpty { null }
        val grandparentName get() = dir.substringBeforeLast('/', "").substringAfterLast('/').ifEmpty { null }
        /** The top folder of a torrent with several files, or null for a single file in the root. */
        val root get() = path.substringBefore('/', "").ifEmpty { null }
    }

    /** What the library holds, so plans can reuse folders and spot duplicates. Paths are library-relative. */
    interface Library {
        /** Size of a file, or null if it isn't there. */
        fun size(path: String): Long?
        /** Folder names directly under "Movies" or "Shows". */
        fun folders(top: String): List<String>
        /** A video under [folder] (library-relative) whose name without extension is [base], if any. */
        fun video(folder: String, base: String): String?
        /** Quality score recorded when the file was imported, if Aurel imported it. */
        fun quality(path: String): Int?
    }

    enum class Action { IMPORT, UPGRADE, DUPLICATE, LOWER, EXISTS, SAMPLE, REVIEW }

    data class Plan(
        val source: String,
        val action: Action,
        /** Library-relative, e.g. "Shows/…/Season 02/… S02E05.mkv"; null for skips and reviews. */
        val destination: String?,
        val identity: Identity?,
        val quality: MediaNameCore.Quality,
        val reason: String,
        /** The file it replaces, for an upgrade. */
        val replaces: String? = null,
    )

    const val MOVIES = "Movies"
    const val SHOWS = "Shows"

    /** Jellyfin's extras folders: a movie's featurettes go there instead of becoming movies of their own. */
    val EXTRAS = mapOf(
        "featurettes" to "featurettes", "featurette" to "featurettes", "extras" to "extras", "extra" to "extras",
        "behind the scenes" to "behind the scenes", "deleted scenes" to "deleted scenes", "interviews" to "interviews",
        "scenes" to "scenes", "shorts" to "shorts", "trailers" to "trailers", "trailer" to "trailers", "other" to "other",
        "bonus" to "extras", "specials" to "extras",
    )

    /** Removes characters no file system takes, keeping names readable. */
    fun safe(s: String): String = s.replace(Regex("""[\\/:*?"<>|\u0000-\u001f]"""), " ")
        .replace(Regex("""\s+"""), " ").trim().trim('.', ' ').take(120).ifEmpty { "Unknown" }

    fun folderName(id: Identity): String =
        safe(id.name) + (id.year?.let { " ($it)" } ?: "") + (id.imdb?.takeIf { IMDB.matches(it) }?.let { " [imdbid-$it]" } ?: "")

    fun movieBase(id: Identity) = safe(id.name) + (id.year?.let { " ($it)" } ?: "")

    fun episodeBase(id: Identity, season: Int, episodes: List<Int>): String {
        val e = episodes.sorted()
        val tag = String.format(Locale.ROOT, "S%02dE%02d", season, e.first()) +
            (if (e.size > 1) String.format(Locale.ROOT, "-E%02d", e.last()) else "")
        return "${safe(id.name)} $tag"
    }

    fun seasonFolder(season: Int) = String.format(Locale.ROOT, "Season %02d", season)

    val IMDB = Regex("""tt\d{5,10}""")
    private val TAG = Regex("""\[imdbid-(tt\d{5,10})]""")
    private val SAMPLE = Regex("""(?i)(?:^|[ ._\-\[(])sample(?:$|[ ._\-\])])""")

    /** "Name (2015) [imdbid-tt…]" → its IMDb id, title and year. */
    fun readFolder(name: String): Triple<String?, String, Int?> {
        val imdb = TAG.find(name)?.groupValues?.get(1)
        val rest = name.replace(TAG, "").trim()
        val y = Regex("""\((\d{4})\)\s*$""").find(rest)
        return Triple(imdb, (if (y != null) rest.substring(0, y.range.first) else rest).trim(), y?.groupValues?.get(1)?.toInt())
    }

    /** The folder for a title already in the library: same IMDb id, else same title (and year when both have one). */
    fun existingFolder(lib: Library, top: String, id: Identity): String? {
        val folders = lib.folders(top)
        id.imdb?.let { imdb -> folders.firstOrNull { readFolder(it).first == imdb }?.let { return it } }
        val want = MediaNameCore.normalize(id.name)
        return folders.firstOrNull { f ->
            val (imdb, title, year) = readFolder(f)
            MediaNameCore.normalize(title) == want && (id.year == null || year == null || year == id.year) &&
                (imdb == null || id.imdb == null)
        }
    }

    /**
     * What a file is: the request it belongs to, else what was confirmed online, else its name.
     * A season or series request still takes the episode numbers from each file's name.
     */
    fun identify(c: Candidate, parsed: MediaNameCore.Parsed): Identity? {
        val req = c.request ?: c.lookup
        if (req != null) {
            if (!req.series) return req.copy(season = null, episodes = emptyList())
            val season = parsed.season ?: req.season ?: (if (parsed.isEpisode) 1 else null)
            val episodes = parsed.episodes.ifEmpty { if (req.episodes.isNotEmpty() && (season == req.season)) req.episodes else emptyList() }
            return req.copy(season = season, episodes = episodes)
        }
        if (parsed.title.isEmpty()) return null
        // Found among the shows but with no episode or season in its name: it waits for the user rather than becoming a movie.
        if (c.hint == "series" && !parsed.isSeries) return Identity("series", parsed.title, parsed.year, null, null, emptyList())
        return if (parsed.isEpisode) Identity("series", parsed.title, parsed.year, null, parsed.season ?: 1, parsed.episodes)
        else if (parsed.isSeasonPack) Identity("series", parsed.title, parsed.year, null, parsed.season, emptyList())
        else Identity("movie", parsed.title, parsed.year)
    }

    fun plan(c: Candidate, lib: Library): Plan {
        val parsed = MediaNameCore.parse(c.name, c.parentName, c.grandparentName)
        val q = parsed.quality
        val ext = MediaNameCore.extension(c.name)
        if (SAMPLE.containsMatchIn(c.name) && c.size < 400L * 1024 * 1024 || c.path.split('/').dropLast(1).any { it.equals("sample", true) || it.equals("samples", true) })
            return Plan(c.path, Action.SAMPLE, null, null, q, "A sample clip")

        val extras = c.path.split('/').dropLast(1).drop(if (c.root != null) 1 else 0)
            .firstNotNullOfOrNull { EXTRAS[it.lowercase(Locale.ROOT)] }
        val id = identify(c, if (extras != null && c.root != null) MediaNameCore.parse(c.root!!) else parsed)
            ?: return Plan(c.path, Action.REVIEW, null, null, q, "The name doesn't say what this is")

        if (id.series) {
            val season = id.season
            if (season == null || id.episodes.isEmpty()) return Plan(c.path, Action.REVIEW, null, id, q, "Episode number not found in the name")
            if (c.request == null && c.lookup == null && id.year == null && parsed.title.length < 2)
                return Plan(c.path, Action.REVIEW, null, id, q, "Series name not found")
            val folder = existingFolder(lib, SHOWS, id) ?: folderName(id)
            val dir = "$SHOWS/$folder/${seasonFolder(season)}"
            return place(c, dir, episodeBase(id, season, id.episodes), ext, id, q, lib)
        }
        if (extras != null) {
            val folder = existingFolder(lib, MOVIES, id) ?: folderName(id)
            val dest = "$MOVIES/$folder/$extras/${safe(c.name.substringBeforeLast('.'))}.$ext"
            return if (lib.size(dest) != null) Plan(c.path, Action.DUPLICATE, null, id, q, "Already in the library")
            else Plan(c.path, Action.IMPORT, dest, id, q, "Extra for ${id.name}")
        }
        // An untracked movie with no year and no online match is too easy to file under the wrong title.
        if (c.request == null && c.lookup == null && id.year == null)
            return Plan(c.path, Action.REVIEW, null, id, q, "No year in the name: check the title")
        val folder = existingFolder(lib, MOVIES, id) ?: folderName(id)
        // A movie split over discs ("CD1", "CD2"): Jellyfin joins "Name (2004) - part1.avi", "- part2.avi".
        val base = movieBase(id) + (parsed.part?.let { " - part$it" } ?: "")
        return place(c, "$MOVIES/$folder", base, ext, id, q, lib)
    }

    private fun place(c: Candidate, dir: String, base: String, ext: String, id: Identity, q: MediaNameCore.Quality, lib: Library): Plan {
        val dest = "$dir/$base.$ext"
        val existing = lib.video(dir, base) ?: return Plan(c.path, Action.IMPORT, dest, id, q, "New")
        val size = lib.size(existing)
        if (size == c.size) return Plan(c.path, Action.DUPLICATE, null, id, q, "Already in the library")
        val old = lib.quality(existing)
            ?: return Plan(c.path, Action.EXISTS, null, id, q, "Another copy is already in the library", replaces = existing)
        return if (q.score > old) Plan(c.path, Action.UPGRADE, dest, id, q, "Better than the copy in the library", replaces = existing)
        else Plan(c.path, Action.LOWER, null, id, q, "The copy in the library is as good or better", replaces = existing)
    }

    /** Forces a plan for a file the user identified by hand (from the review list). */
    fun planManual(c: Candidate, id: Identity, lib: Library, replace: Boolean): Plan {
        val p = plan(c.copy(request = id, lookup = null), lib)
        if (!replace || p.action !in setOf(Action.EXISTS, Action.LOWER) || p.replaces == null) return p
        val dest = p.replaces.substringBeforeLast('/') + "/" + p.replaces.substringAfterLast('/').substringBeforeLast('.') + "." + MediaNameCore.extension(c.name)
        return p.copy(action = Action.UPGRADE, destination = dest, reason = "Replaces the copy in the library")
    }

    // --- Subtitles ---------------------------------------------------------------------------

    private val LANGS = linkedMapOf(
        "ara" to listOf("ar", "ara", "arabic", "arab", "عربي", "العربية"),
        "eng" to listOf("en", "eng", "english"),
        "fre" to listOf("fr", "fre", "fra", "french", "francais", "français"),
        "spa" to listOf("es", "spa", "spanish", "espanol", "español", "latino"),
        "ger" to listOf("de", "ger", "deu", "german", "deutsch"),
        "ita" to listOf("it", "ita", "italian"),
        "por" to listOf("pt", "por", "portuguese", "pob", "ptbr", "pt-br", "brazilian"),
        "rus" to listOf("ru", "rus", "russian"),
        "tur" to listOf("tr", "tur", "turkish"),
        "jpn" to listOf("ja", "jpn", "japanese"),
        "kor" to listOf("ko", "kor", "korean"),
        "chi" to listOf("zh", "chi", "zho", "chinese", "chs", "cht"),
        "hin" to listOf("hi", "hin", "hindi"),
        "per" to listOf("fa", "per", "fas", "persian", "farsi"),
        "heb" to listOf("he", "heb", "hebrew"),
        "dut" to listOf("nl", "dut", "nld", "dutch"),
        "pol" to listOf("pl", "pol", "polish"),
        "swe" to listOf("sv", "swe", "swedish"),
        "ind" to listOf("id", "ind", "indonesian"),
        "gre" to listOf("el", "gre", "ell", "greek"),
        "rum" to listOf("ro", "rum", "ron", "romanian"),
        "urd" to listOf("ur", "urd", "urdu"),
    )
    private val LANG_OF = LANGS.flatMap { (code, names) -> names.map { it to code } }.toMap()

    /** Every language known here: its three-letter code and its two-letter one. */
    val languages: List<Pair<String, String>> = LANGS.map { (code, names) -> code to (names.firstOrNull { it.length == 2 } ?: code) }

    /** "ara" from "ar", "Arabic" or "ara"; null if unknown. */
    fun languageCode(s: String): String? = LANG_OF[s.lowercase(Locale.ROOT).trim()]

    /** The extension for downloaded subtitles, from their first bytes; null when it is something else (a web page, an archive). */
    fun subtitleFormat(bytes: ByteArray): String? {
        val head = String(bytes, 0, minOf(bytes.size, 4096), Charsets.UTF_8).removePrefix("\uFEFF").trimStart()
        return when {
            head.startsWith("WEBVTT") -> "vtt"
            head.startsWith("[Script Info]", ignoreCase = true) -> "ass"
            "-->" in head.replace("\u0000", "") -> "srt"
            else -> null
        }
    }

    data class SubInfo(val lang: String?, val forced: Boolean, val sdh: Boolean)

    /** Language and flags of a subtitle from the part of its name after the video's ("…en.forced.srt", "2_English.srt"). */
    fun subtitleInfo(name: String, videoBase: String? = null): SubInfo {
        var rest = name.substringBeforeLast('.')
        if (videoBase != null && rest.startsWith(videoBase, ignoreCase = true)) rest = rest.substring(videoBase.length)
        val tokens = rest.lowercase(Locale.ROOT).split(Regex("""[ ._\-()\[\],]+""")).filter { it.isNotEmpty() }
        // Two-letter codes are only trusted after the video's name, where they can't be part of a title.
        val lang = tokens.asReversed().firstNotNullOfOrNull { t -> LANG_OF[t]?.takeIf { t.length > 2 || videoBase != null || tokens.size <= 2 } }
        return SubInfo(lang, "forced" in tokens || "foreign" in tokens, "sdh" in tokens || "cc" in tokens || "hi" in tokens && lang != "hin")
    }

    /** The name for a subtitle beside [videoBase]: "… .ara.srt", "… .eng.forced.srt", "… .eng.2.srt" when taken. */
    fun subtitleName(videoBase: String, info: SubInfo, ext: String, taken: (String) -> Boolean): String {
        val stem = videoBase + (info.lang?.let { ".$it" } ?: "") + (if (info.forced) ".forced" else "") + (if (info.sdh) ".sdh" else "")
        var name = "$stem.$ext"
        var n = 2
        while (taken(name)) name = "$stem.${n++}.$ext"
        return name
    }

    /**
     * The subtitles that belong to [video] among [subs] (all download-relative): beside it with the
     * same name start, or in a Subs folder of its torrent: Subs/<video name>/… for a season pack,
     * or the whole Subs folder when the torrent has only one video.
     */
    fun subtitlesFor(video: String, subs: List<String>, videosInRoot: Int): List<String> {
        val dir = video.substringBeforeLast('/', "")
        val base = video.substringAfterLast('/').substringBeforeLast('.')
        val ep = MediaNameCore.parse(video.substringAfterLast('/')).let { p ->
            if (p.isEpisode) String.format(Locale.ROOT, "S%02dE%02d", p.season ?: 1, p.episodes.first()) else null
        }
        return subs.filter { s ->
            val sDir = s.substringBeforeLast('/', "")
            val sName = s.substringAfterLast('/')
            when {
                sDir == dir -> sName.startsWith(base, ignoreCase = true) || (videosInRoot == 1 && dir.isNotEmpty())
                sDir.startsWith(if (dir.isEmpty()) "" else "$dir/") && sDir.substring(if (dir.isEmpty()) 0 else dir.length + 1)
                    .split('/').firstOrNull()?.lowercase(Locale.ROOT) in setOf("subs", "sub", "subtitles", "subtitle") -> {
                    val inner = sDir.substring(if (dir.isEmpty()) 0 else dir.length + 1).split('/')
                    when {
                        inner.size >= 2 -> inner[1].equals(base, ignoreCase = true) || (ep != null && inner[1].contains(ep, ignoreCase = true))
                        videosInRoot == 1 -> true
                        else -> sName.startsWith(base, ignoreCase = true) || (ep != null && sName.contains(ep, ignoreCase = true))
                    }
                }
                else -> false
            }
        }
    }
}
