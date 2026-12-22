package com.aurel.home

import java.net.URI
import java.util.Locale

/**
 * The download manager's pure logic: what a link is, how the two clients' states map onto one set,
 * and how numbers and times read on screen. Pure Kotlin so it can be tested on the JVM.
 */
object DownloadsCore {
    enum class Kind { TORRENT, HTTP }

    /** One state set for aria2 and qBittorrent. */
    enum class State { ACTIVE, WAITING, PAUSED, CHECKING, METADATA, SEEDING, COMPLETE, ERROR }

    enum class Filter { ALL, ACTIVE, PAUSED, DONE, FAILED;
        fun accepts(s: State) = when (this) {
            ALL -> true
            ACTIVE -> s == State.ACTIVE || s == State.WAITING || s == State.CHECKING || s == State.METADATA
            PAUSED -> s == State.PAUSED
            DONE -> s == State.COMPLETE || s == State.SEEDING
            FAILED -> s == State.ERROR
        }
    }

    enum class Sort { QUEUE, NAME, PROGRESS, SIZE, SPEED }

    data class Item(
        /** "aria2" or "qbittorrent". */
        val client: String,
        /** aria2's gid or qBittorrent's hash. */
        val key: String,
        val name: String,
        val kind: Kind,
        val state: State,
        val size: Long = 0,
        val done: Long = 0,
        val downSpeed: Long = 0,
        val upSpeed: Long = 0,
        /** Seconds left, -1 when unknown. */
        val eta: Long = -1,
        val connections: Int = 0,
        val seeders: Int = 0,
        val uploaded: Long = 0,
        val dir: String = "",
        val error: String? = null,
        /** The link or magnet it was added from, when the client keeps it. */
        val link: String? = null,
        /** Seconds since 1970, 0 when unknown. */
        val added: Long = 0,
        val queue: Int = 0,
        val files: Int = 0,
    ) {
        val id get() = "$client:$key"
        val fraction: Double get() = when {
            state == State.COMPLETE || state == State.SEEDING -> 1.0
            size > 0 -> (done.toDouble() / size).coerceIn(0.0, 1.0)
            else -> 0.0
        }
        val percent: Int get() = (fraction * 100).toInt().coerceIn(0, 100)
        val ratio: Double get() = if (size > 0) uploaded.toDouble() / size else 0.0
        val running get() = state == State.ACTIVE || state == State.CHECKING || state == State.METADATA || state == State.SEEDING
        val finished get() = state == State.COMPLETE || state == State.SEEDING
    }

    data class Totals(val down: Long, val up: Long, val active: Int, val waiting: Int, val stopped: Int)

    // --- states ---------------------------------------------------------------------------------

    /** aria2's status words, with whether it is a torrent that already has everything and is giving back. */
    fun ariaState(status: String, seeder: Boolean, hasMetadata: Boolean = true, verifying: Boolean = false): State = when {
        verifying -> State.CHECKING
        status == "active" -> when {
            !hasMetadata -> State.METADATA
            seeder -> State.SEEDING
            else -> State.ACTIVE
        }
        status == "waiting" -> State.WAITING
        status == "paused" -> State.PAUSED
        status == "complete" -> State.COMPLETE
        status == "error" -> State.ERROR
        else -> State.WAITING
    }

    fun qbitState(s: String): State = when (s) {
        "error", "missingFiles" -> State.ERROR
        "uploading", "stalledUP", "forcedUP", "queuedUP" -> State.SEEDING
        "pausedUP", "stoppedUP" -> State.COMPLETE
        "pausedDL", "stoppedDL" -> State.PAUSED
        "queuedDL" -> State.WAITING
        "checkingUP", "checkingDL", "checkingResumeData", "moving" -> State.CHECKING
        "metaDL", "forcedMetaDL" -> State.METADATA
        else -> State.ACTIVE // downloading, stalledDL, forcedDL, allocating
    }

    // --- links ----------------------------------------------------------------------------------

    enum class LinkType { MAGNET, TORRENT_URL, METALINK_URL, HTTP, FTP, SFTP, INFO_HASH, INVALID }

    private val HASH40 = Regex("""(?i)^[0-9a-f]{40}$""")
    private val HASH32 = Regex("""(?i)^[a-z2-7]{32}$""")

    private val magnetHash = Regex("""(?i)[?&]xt=urn:btih:([a-f0-9]{40}|[a-z2-7]{32})(?=&|$)""")

    fun linkType(raw: String): LinkType {
        val s = raw.trim()
        if (s.startsWith("magnet:?", ignoreCase = true))
            return if (magnetHash.containsMatchIn(s)) LinkType.MAGNET else LinkType.INVALID
        if (HASH40.matches(s) || HASH32.matches(s)) return LinkType.INFO_HASH
        val uri = runCatching { URI(s) }.getOrNull() ?: return LinkType.INVALID
        if (uri.host.isNullOrEmpty() || uri.port > 65535) return LinkType.INVALID
        val path = uri.path.orEmpty().lowercase(Locale.ROOT)
        return when (uri.scheme?.lowercase(Locale.ROOT)) {
            "http", "https" -> when {
                path.endsWith(".torrent") -> LinkType.TORRENT_URL
                path.endsWith(".metalink") || path.endsWith(".meta4") -> LinkType.METALINK_URL
                else -> LinkType.HTTP
            }
            "ftp" -> LinkType.FTP
            "sftp" -> LinkType.SFTP
            else -> LinkType.INVALID
        }
    }

    /** Magnets, .torrent links and bare info hashes go to a torrent client; everything else needs aria2. */
    fun isTorrentLike(t: LinkType) = t == LinkType.MAGNET || t == LinkType.TORRENT_URL || t == LinkType.INFO_HASH

    fun kindOf(t: LinkType) = if (isTorrentLike(t)) Kind.TORRENT else Kind.HTTP

    data class ParsedLink(val link: String, val type: LinkType)

    data class ParsedLinks(val links: List<ParsedLink>, val rejected: List<String>)

    /** Reads what the user pasted: one link per line (or separated by spaces), duplicates dropped, hashes made into magnets. */
    fun parseLinks(text: String): ParsedLinks {
        val seen = HashSet<Any>()
        val ok = mutableListOf<ParsedLink>()
        val bad = mutableListOf<String>()
        // Commas and semicolons inside a path or a signed query belong to the URL.
        val separator = Regex("""(?i)[\s،؛]+|[,;](?=<?["']?(?:https?://|s?ftp://|magnet:\?))""")
        for (raw in text.split(separator)) {
            val token = raw.trimEnd(',', ';').trim('<', '>', '"', '\'')
            if (token.isEmpty()) continue
            val type = linkType(token)
            if (type == LinkType.INVALID) { bad += token; continue }
            val link = if (type == LinkType.INFO_HASH) "magnet:?xt=urn:btih:$token" else token
            val key = if (link.startsWith("magnet:", true)) {
                magnetHash.find(link)!!.groupValues[1].lowercase(Locale.ROOT)
            } else {
                // URI equality ignores scheme and host case, but keeps path, credentials and query case.
                URI(link)
            }
            if (seen.add(key)) ok += ParsedLink(link, if (type == LinkType.INFO_HASH) LinkType.MAGNET else type)
        }
        return ParsedLinks(ok, bad)
    }

    /** The "dn" (display name) of a magnet, else null. */
    fun magnetName(link: String): String? = Regex("""[?&]dn=([^&]+)""").find(link)?.groupValues?.get(1)?.let {
        runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrNull()?.takeIf(String::isNotBlank)
    }

    /** What to call a download until the client knows: the magnet's name, or the last part of the address. */
    fun displayName(link: String): String {
        if (link.startsWith("magnet:", true)) return magnetName(link) ?: magnetHash.find(link)?.groupValues?.get(1).orEmpty()
        val path = link.substringBefore('#').substringBefore('?').trimEnd('/')
        val last = path.substringAfterLast('/').ifEmpty { path.substringAfter("://").substringBefore('/') }
        return runCatching { java.net.URLDecoder.decode(last.replace("+", "%2B"), "UTF-8") }.getOrDefault(last).ifEmpty { link.take(60) }
    }

    /** A name safe for a file ("a/b:c" → "a b c"); null when nothing is left. */
    fun safeFileName(s: String): String? = s.replace(Regex("""[\\/:*?"<>|\u0000-\u001f]"""), " ").replace(Regex("""\s+"""), " ").trim().trim('.').take(200).ifEmpty { null }

    // --- options --------------------------------------------------------------------------------

    /** What the user can set when adding. Folders are as the clients see them ("/media/Downloads/…"). */
    data class AddOptions(
        val dir: String = AUTO_DIR,
        /** File name for a single direct download; empty keeps the server's. */
        val out: String = "",
        /** Connections per server for direct downloads. */
        val connections: Int = 8,
        /** Bytes per second, 0 for no limit. */
        val maxSpeed: Long = 0,
        val paused: Boolean = false,
        val referer: String = "",
        val userAgent: String = "",
        val cookie: String = "",
        val user: String = "",
        val password: String = "",
        /** Extra request headers, one "Name: value" per line. */
        val headers: String = "",
        /** Seeding stops at this share ratio; 0 leaves the client's own rule. */
        val seedRatio: Double = 0.0,
    )

    const val DEFAULT_DIR = "/media/Downloads"
    /** Movies or Shows, guessed from the name before the download starts. */
    const val AUTO_DIR = "auto"
    val FOLDERS = listOf(AUTO_DIR, MediaFoldersCore.GUEST_DL_MOVIES, MediaFoldersCore.GUEST_DL_SHOWS, "/media/Downloads", "/media/Downloads/Files", "/media/Downloads/Music")

    /**
     * The folder for a download named [name]: the one picked, or with [AUTO_DIR] Downloads/Shows for an episode or a season,
     * Downloads/Movies for any other torrent or video, Downloads for everything else.
     */
    fun dirFor(dir: String, name: String, torrent: Boolean): String {
        if (dir != AUTO_DIR) return cleanDir(dir)
        val video = MediaNameCore.isVideo(name)
        if (!torrent && !video) return DEFAULT_DIR
        return MediaFoldersCore.guestFor(MediaFoldersCore.kindOf(if (video) name.substringBeforeLast('.') else name))
    }

    /** Only places under the media folder; anything else (".." included) becomes the default. */
    fun cleanDir(dir: String): String {
        val d = dir.trim().trimEnd('/')
        if (d.isEmpty() || !(d == "/media" || d.startsWith("/media/")) || d.split('/').any { it == ".." }) return DEFAULT_DIR
        return d
    }

    /** "2M", "500K", "1.5m" or "800" (KB/s) → bytes per second; null if it is not a rate. */
    fun parseRate(text: String): Long? {
        if (text.isBlank()) return 0
        val t = text.trim().lowercase(Locale.ROOT).removeSuffix("/s").removeSuffix("b").trim()
            .replace('٫', '.').map { it.digitToIntOrNull()?.digitToChar() ?: it }.joinToString("")
        val m = Regex("""^(\d+(?:[.,]\d+)?)\s*([kmg]?)$""").find(t) ?: return null
        val n = m.groupValues[1].replace(',', '.').toDouble()
        val mult = when (m.groupValues[2]) { "g" -> 1L shl 30; "m" -> 1L shl 20; "k", "" -> 1L shl 10; else -> 1L }
        val bytes = n * mult
        return if (bytes >= Long.MAX_VALUE.toDouble() || (n > 0 && bytes < 1)) null else bytes.toLong()
    }

    /** The header lines for aria2 ("Referer: …", "Cookie: …", "User-Agent: …" kept apart where aria2 has an option). */
    fun headerLines(o: AddOptions): List<String> = o.headers.lines().map(String::trim).filter { it.contains(':') && !it.startsWith(":") }

    // --- text -----------------------------------------------------------------------------------

    fun sizeText(bytes: Long): String = when {
        bytes < 0 -> "?"
        bytes >= 1L shl 40 -> String.format(Locale.ROOT, "%.2f TB", bytes / 1099511627776.0)
        bytes >= 1L shl 30 -> String.format(Locale.ROOT, "%.2f GB", bytes / 1073741824.0)
        bytes >= 1L shl 20 -> String.format(Locale.ROOT, "%.1f MB", bytes / 1048576.0)
        bytes >= 1L shl 10 -> String.format(Locale.ROOT, "%d KB", bytes shr 10)
        else -> "$bytes B"
    }

    fun speedText(bytesPerSecond: Long): String = if (bytesPerSecond <= 0) "0 KB/s" else sizeText(bytesPerSecond) + "/s"

    /** 45 s, 12 min, 3 h 20 min, 2 d 4 h; empty when unknown. */
    fun etaText(seconds: Long): String = when {
        seconds < 0 || seconds >= 100L * 86400 -> ""
        seconds < 60 -> "$seconds s"
        seconds < 3600 -> "${seconds / 60} min"
        seconds < 86400 -> "${seconds / 3600} h ${(seconds % 3600) / 60} min"
        else -> "${seconds / 86400} d ${(seconds % 86400) / 3600} h"
    }

    // --- lists ----------------------------------------------------------------------------------

    fun filter(items: List<Item>, filter: Filter, query: String): List<Item> {
        val q = query.trim().lowercase(Locale.ROOT)
        return items.filter { filter.accepts(it.state) && (q.isEmpty() || it.name.lowercase(Locale.ROOT).contains(q)) }
    }

    private fun rank(s: State) = when (s) { State.ACTIVE, State.CHECKING, State.METADATA -> 0; State.WAITING -> 1; State.PAUSED -> 2; State.ERROR -> 3; else -> 4 }

    fun sort(items: List<Item>, by: Sort): List<Item> = when (by) {
        Sort.QUEUE -> items.sortedWith(compareBy({ it.state == State.COMPLETE || it.state == State.SEEDING }, { rank(it.state) }, { it.queue }))
        Sort.NAME -> items.sortedBy { it.name.lowercase(Locale.ROOT) }
        Sort.PROGRESS -> items.sortedByDescending { it.fraction }
        Sort.SIZE -> items.sortedByDescending { it.size }
        Sort.SPEED -> items.sortedByDescending { it.downSpeed + it.upSpeed }
    }

    fun counts(items: List<Item>): Map<Filter, Int> = Filter.values().associateWith { f -> items.count { f.accepts(it.state) } }

    fun totals(items: List<Item>): Totals = Totals(items.sumOf { it.downSpeed }, items.sumOf { it.upSpeed },
        items.count { it.state == State.ACTIVE || it.state == State.SEEDING || it.state == State.METADATA || it.state == State.CHECKING },
        items.count { it.state == State.WAITING }, items.count { it.state == State.PAUSED || it.state == State.COMPLETE || it.state == State.ERROR })
}
