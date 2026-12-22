package com.aurel.home

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

/**
 * The Stremio addon protocol (https://github.com/Stremio/stremio-addon-sdk/blob/master/docs/protocol.md),
 * the parts Aurel uses: manifests, catalog search, meta, streams and subtitles. Pure Kotlin, unit tested;
 * [Stremio] does the network calls.
 */
object StremioCore {
    data class Catalog(
        val type: String, val id: String, val name: String, val search: Boolean, val searchRequired: Boolean,
        /** Genre filter options, and whether one must be given. */
        val genres: List<String> = emptyList(), val genreRequired: Boolean = false,
        /** Some other extra (not search, genre or skip) is required: the catalog can't be browsed plainly. */
        val otherRequired: Boolean = false,
    ) {
        val browsable get() = (type == "movie" || type == "series") && !searchRequired && !otherRequired && (!genreRequired || genres.isNotEmpty())
    }

    data class Resource(val name: String, val types: List<String>?, val idPrefixes: List<String>?)

    data class Manifest(
        val id: String,
        val name: String,
        val version: String,
        val description: String,
        val logo: String?,
        val types: List<String>,
        val idPrefixes: List<String>?,
        val resources: List<Resource>,
        val catalogs: List<Catalog>,
        /** The addon has a page for its own settings, at <address>/configure. */
        val configurable: Boolean = false,
    ) {
        /** Whether this addon answers [resource] requests for [type] and [id]. */
        fun supports(resource: String, type: String, id: String? = null): Boolean {
            val r = resources.firstOrNull { it.name == resource } ?: return false
            if (type !in (r.types ?: types)) return false
            val prefixes = r.idPrefixes ?: idPrefixes
            return id == null || prefixes == null || prefixes.any { id.startsWith(it) }
        }

        val searchCatalogs get() = catalogs.filter { it.search }

        /** What an addon offers, for sorting: sources (streams), subtitles, catalogs and metadata. */
        val kinds get() = listOfNotNull(
            "sources".takeIf { resources.any { it.name == "stream" } },
            "subtitles".takeIf { resources.any { it.name == "subtitles" } },
            "catalogs".takeIf { catalogs.isNotEmpty() || resources.any { it.name == "meta" || it.name == "catalog" } },
        )

        fun summary() = listOf(
            "catalog" to (catalogs.isNotEmpty()), "meta" to resources.any { it.name == "meta" },
            "stream" to resources.any { it.name == "stream" }, "subtitles" to resources.any { it.name == "subtitles" },
        ).filter { it.second }.map { it.first }
    }

    /**
     * The base URL of an addon from what a user pastes: a manifest link, a stremio:// link or the
     * base itself. Null if it isn't an http(s) URL.
     */
    fun normalizeUrl(input: String): String? {
        var s = input.trim()
        for (scheme in listOf("stremio://", "nuvio://")) if (s.startsWith(scheme, ignoreCase = true)) s = "https://" + s.substring(scheme.length)
        if (!Regex("""(?i)^https?://[^\s/?#]+[^\s]*$""").matches(s)) return null
        s = s.substringBefore('#')
        s = s.removeSuffix("/").removeSuffix("/manifest.json").removeSuffix("/")
        return s
    }

    fun parseManifest(o: JSONObject): Manifest {
        val types = o.optJSONArray("types").strings()
        val resources = o.optJSONArray("resources")?.let { arr ->
            (0 until arr.length()).mapNotNull { i ->
                when (val r = arr.get(i)) {
                    is String -> Resource(r, null, null)
                    is JSONObject -> Resource(r.optString("name"), r.optJSONArray("types")?.strings(), r.optJSONArray("idPrefixes")?.strings())
                    else -> null
                }
            }
        }.orEmpty()
        val catalogs = o.optJSONArray("catalogs")?.let { arr ->
            (0 until arr.length()).map { i ->
                val c = arr.getJSONObject(i)
                val extra = c.optJSONArray("extra")
                val searchExtra = extra?.let { e -> (0 until e.length()).map(e::getJSONObject).firstOrNull { it.optString("name") == "search" } }
                val legacy = c.optJSONArray("extraSupported")?.strings().orEmpty()
                val required = c.optJSONArray("extraRequired")?.strings().orEmpty()
                val extras = extra?.let { e -> (0 until e.length()).map(e::getJSONObject) }.orEmpty()
                val genre = extras.firstOrNull { it.optString("name") == "genre" }
                val genreOptions = genre?.optJSONArray("options")?.strings().orEmpty()
                val genreRequired = genre?.optBoolean("isRequired") == true || "genre" in required
                val otherRequired = extras.any { it.optBoolean("isRequired") && it.optString("name") !in setOf("search", "genre", "skip") } ||
                    required.any { it !in setOf("search", "genre", "skip") }
                Catalog(
                    c.optString("type"), c.optString("id"), c.optString("name", c.optString("id")),
                    search = searchExtra != null || "search" in legacy,
                    searchRequired = searchExtra?.optBoolean("isRequired") == true || "search" in required,
                    genres = genreOptions, genreRequired = genreRequired, otherRequired = otherRequired,
                )
            }
        }.orEmpty()
        val id = o.optString("id")
        require(!(o.has("scrapers") && !o.has("resources"))) { "This is a Nuvio plugin repository (JavaScript scrapers), which can't run here. Stremio addons, including the ones Nuvio uses, work." }
        require(id.isNotEmpty() && o.has("name")) { "This is not a Stremio addon manifest" }
        return Manifest(
            id, o.optString("name"), o.optString("version"), o.optString("description"),
            o.optString("logo").takeIf { it.startsWith("https://") || it.startsWith("http://") },
            types, o.optJSONArray("idPrefixes")?.strings(), resources, catalogs,
            o.optJSONObject("behaviorHints")?.let { it.optBoolean("configurable") || it.optBoolean("configurationRequired") } == true,
        )
    }

    /** "…/stream/series/tt0944947%3A1%3A2.json", with extra arguments as in the protocol ("search=the%20wire"). */
    fun resourceUrl(base: String, resource: String, type: String, id: String, extra: Map<String, String> = emptyMap()): String {
        val e = if (extra.isEmpty()) "" else "/" + extra.entries.joinToString("&") { "${enc(it.key)}=${enc(it.value)}" }
        return "$base/$resource/${enc(type)}/${enc(id)}$e.json"
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    data class MetaPreview(val id: String, val type: String, val name: String, val year: Int?, val poster: String?, val description: String?) {
        fun json(): JSONObject = JSONObject().put("id", id).put("type", type).put("name", name)
            .put("year", year ?: JSONObject.NULL).put("poster", poster ?: JSONObject.NULL).put("description", description ?: JSONObject.NULL)
    }

    data class Video(val id: String, val season: Int, val episode: Int, val title: String, val released: String?)

    data class Meta(
        val id: String, val type: String, val name: String, val year: Int?, val poster: String?, val background: String?,
        val description: String?, val genres: List<String>, val runtime: String?, val videos: List<Video>,
        val rating: String? = null, val released: String? = null, val cast: List<String> = emptyList(),
        val directors: List<String> = emptyList(), val country: String? = null, val trailer: String? = null,
    ) {
        fun json(): JSONObject = JSONObject().put("id", id).put("type", type).put("name", name)
            .put("year", year ?: JSONObject.NULL).put("poster", poster ?: JSONObject.NULL).put("background", background ?: JSONObject.NULL)
            .put("description", description ?: JSONObject.NULL).put("genres", JSONArray(genres)).put("runtime", runtime ?: JSONObject.NULL)
            .put("rating", rating ?: JSONObject.NULL).put("released", released ?: JSONObject.NULL).put("cast", JSONArray(cast))
            .put("directors", JSONArray(directors)).put("country", country ?: JSONObject.NULL).put("trailer", trailer ?: JSONObject.NULL)
            .put("seasons", JSONArray(videos.map { it.season }.filter { it > 0 }.distinct().sorted().let { s -> if (s.isEmpty()) videos.map { it.season }.distinct() else s }))
            .put("videos", JSONArray(videos.map {
                JSONObject().put("id", it.id).put("season", it.season).put("episode", it.episode).put("title", it.title).put("released", it.released ?: JSONObject.NULL)
            }))
    }

    /** First year in "2008", "2008–2013" or "2019-". */
    fun year(o: JSONObject): Int? =
        o.optInt("year", 0).takeIf { it in 1870..2200 }
            ?: Regex("""(18|19|20|21)\d{2}""").find(o.optString("releaseInfo").ifEmpty { o.optString("year") })?.value?.toInt()

    private fun httpsOrNull(s: String?) = s?.takeIf { it.startsWith("https://") || it.startsWith("http://") }

    fun parseMetas(o: JSONObject): List<MetaPreview> = o.optJSONArray("metas")?.let { arr ->
        (0 until arr.length()).mapNotNull { i ->
            val m = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = m.optString("id").ifEmpty { m.optString("imdb_id") }
            if (id.isEmpty() || m.optString("name").isEmpty()) return@mapNotNull null
            MetaPreview(id, m.optString("type"), m.optString("name"), year(m), httpsOrNull(m.optString("poster")), m.optString("description").ifEmpty { null })
        }
    }.orEmpty()

    fun parseMeta(o: JSONObject): Meta? {
        val m = o.optJSONObject("meta") ?: return null
        val videos = m.optJSONArray("videos")?.let { arr ->
            (0 until arr.length()).mapNotNull { i ->
                val v = arr.optJSONObject(i) ?: return@mapNotNull null
                val season = v.optInt("season", -1); val ep = v.optInt("episode", v.optInt("number", -1))
                if (season < 0 || ep < 0) return@mapNotNull null
                Video(v.optString("id"), season, ep, v.optString("name", v.optString("title")).ifEmpty { "Episode $ep" }, v.optString("released").ifEmpty { null })
            }
        }.orEmpty().sortedWith(compareBy({ it.season }, { it.episode }))
        return Meta(
            m.optString("id"), m.optString("type"), m.optString("name"), year(m), httpsOrNull(m.optString("poster")),
            httpsOrNull(m.optString("background")), m.optString("description").ifEmpty { null },
            (m.optJSONArray("genres") ?: m.optJSONArray("genre"))?.strings().orEmpty(), m.optString("runtime").ifEmpty { null }, videos,
            m.optString("imdbRating").ifEmpty { null }, m.optString("released").ifEmpty { null }?.take(10),
            (m.optJSONArray("cast") ?: m.optJSONObject("app_extras")?.optJSONArray("cast"))?.strings().orEmpty(),
            (m.optJSONArray("director") ?: m.optJSONArray("directors"))?.strings().orEmpty(), m.optString("country").ifEmpty { null }, DiscoverCore.trailerUrl(m),
        )
    }

    data class Stream(
        val addon: String,
        val name: String,
        val title: String,
        val infoHash: String?,
        val fileIdx: Int?,
        val url: String?,
        val filename: String?,
        val trackers: List<String>,
        val seeders: Int?,
        val sizeBytes: Long?,
        val quality: MediaNameCore.Quality,
    ) {
        val torrent get() = infoHash != null
        /** The release name: the filename hint, else the stream title's first line. */
        val release get() = filename ?: title.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        val seasonPack get() = MediaNameCore.parse(release).isSeasonPack ||
            (title.lineSequence().firstOrNull()?.let { MediaNameCore.parse(it).isSeasonPack } == true)

        fun magnet(): String? = infoHash?.let { h ->
            "magnet:?xt=urn:btih:$h" + (if (release.isNotEmpty()) "&dn=${enc(release)}" else "") +
                trackers.joinToString("") { "&tr=${enc(it)}" }
        }

        fun json(rank: Int): JSONObject = JSONObject().put("addon", addon).put("name", name).put("title", title)
            .put("infoHash", infoHash ?: JSONObject.NULL).put("fileIdx", fileIdx ?: JSONObject.NULL).put("url", url ?: JSONObject.NULL)
            .put("filename", filename ?: JSONObject.NULL).put("trackers", JSONArray(trackers)).put("seeders", seeders ?: JSONObject.NULL)
            .put("size", sizeBytes ?: JSONObject.NULL).put("quality", quality.label).put("resolution", quality.resolution)
            .put("score", quality.score).put("seasonPack", seasonPack).put("rank", rank).put("release", release)
    }

    private val SEEDERS = Regex("""(?:👤|seeders?:?|seeds?:?|S:)\s*(\d{1,7})""", RegexOption.IGNORE_CASE)
    private val SIZE = Regex("""(\d+(?:[.,]\d+)?)\s*(TB|GB|MB|GiB|MiB|TiB)\b""", RegexOption.IGNORE_CASE)
    private val HASH = Regex("""^[0-9a-fA-F]{40}$""")

    fun size(text: String): Long? = SIZE.findAll(text).lastOrNull()?.let { m ->
        val n = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        val mul = when (m.groupValues[2].uppercase(Locale.ROOT)) { "TB", "TIB" -> 1L shl 40; "GB", "GIB" -> 1L shl 30; else -> 1L shl 20 }
        (n * mul).toLong()
    }

    fun parseStreams(o: JSONObject, addon: String): List<Stream> = o.optJSONArray("streams")?.let { arr ->
        (0 until arr.length()).mapNotNull { i ->
            val s = arr.optJSONObject(i) ?: return@mapNotNull null
            val hash = s.optString("infoHash").takeIf { HASH.matches(it) }?.lowercase(Locale.ROOT)
            val url = s.optString("url").takeIf { it.startsWith("http://") || it.startsWith("https://") || it.startsWith("magnet:") }
            if (hash == null && url == null) return@mapNotNull null
            val magnetHash = url?.takeIf { it.startsWith("magnet:") }?.let { Regex("""btih:([0-9a-fA-F]{40})""").find(it)?.groupValues?.get(1)?.lowercase(Locale.ROOT) }
            val title = s.optString("title").ifEmpty { s.optString("description") }
            val name = s.optString("name")
            val hints = s.optJSONObject("behaviorHints")
            val filename = hints?.optString("filename")?.ifEmpty { null }
            val trackers = s.optJSONArray("sources")?.strings().orEmpty()
                .filter { it.startsWith("tracker:") }.map { it.removePrefix("tracker:") }
            val text = "$name\n$title"
            Stream(
                addon, name, title, hash ?: magnetHash, s.optInt("fileIdx", -1).takeIf { it >= 0 },
                url?.takeUnless { it.startsWith("magnet:") }, filename, trackers,
                SEEDERS.find(title)?.groupValues?.get(1)?.toIntOrNull(),
                hints?.optLong("videoSize", 0)?.takeIf { it > 0 } ?: size(title),
                MediaNameCore.quality(listOfNotNull(filename, text).joinToString(" ")),
            )
        }
    }.orEmpty()

    /** A stream as [Stream.json] gave it to a screen, sent back to download. */
    fun streamFromJson(o: JSONObject): Stream? {
        val hash = o.optString("infoHash").takeIf { HASH.matches(it) }?.lowercase(Locale.ROOT)
        val url = o.optString("url").takeIf { it.startsWith("http://") || it.startsWith("https://") }
        if (hash == null && url == null) return null
        val filename = o.optString("filename").takeIf { it.isNotEmpty() && it != "null" }
        val title = o.optString("title")
        return Stream(
            o.optString("addon", "Addon"), o.optString("name"), title, hash, o.optInt("fileIdx", -1).takeIf { it >= 0 && !o.isNull("fileIdx") }, url,
            filename, o.optJSONArray("trackers").strings().filter { it.startsWith("udp://") || it.startsWith("http://") || it.startsWith("https://") || it.startsWith("wss://") }.take(30),
            o.optInt("seeders", -1).takeIf { it >= 0 && !o.isNull("seeders") }, o.optLong("size", 0).takeIf { it > 0 },
            MediaNameCore.quality(listOfNotNull(filename, o.optString("name"), title).joinToString(" ")),
        )
    }

    /** What the user wants in, or out of, a release besides its resolution and size. */
    data class Taste(
        /** Words that rule a release out, and words that put it first; matched as whole words, case ignored. */
        val blocked: List<String> = emptyList(), val preferred: List<String> = emptyList(),
        /** "any", "hevc" (first when there is one: smaller files) or "avc" (never HEVC or AV1: older players). */
        val codec: String = "any",
        val noHdr: Boolean = false,
        /** No releases that name a dubbing language, unless they also carry the original one ("MULTI"). */
        val originalOnly: Boolean = false,
    ) {
        private fun words(s: Stream) = " " + MediaNameCore.spaced("${s.release} ${s.name} ${s.title}").lowercase(Locale.ROOT).replace(NOT_WORD, " ") + " "
        private fun String.has(word: String) = contains(" " + word.lowercase(Locale.ROOT).replace(NOT_WORD, " ").trim() + " ")

        fun allows(s: Stream): Boolean {
            if (noHdr && s.quality.hdr) return false
            if (codec == "avc" && s.quality.codec in setOf("x265", "AV1")) return false
            if (originalOnly) MediaNameCore.parse(s.release).languages.let { l -> if ("multi" !in l && l.any { it in DUBS }) return false }
            if (blocked.isEmpty()) return true
            val w = words(s)
            return blocked.none { w.has(it) }
        }

        fun bonus(s: Stream): Int {
            val w = if (preferred.isEmpty()) "" else words(s)
            return (if (codec == "hevc" && s.quality.codec == "x265") 45 else 0) + minOf(2, preferred.count { w.has(it) }) * 60
        }

        companion object {
            private val NOT_WORD = Regex("""[^\p{L}\p{N}]+""")
            private val DUBS = setOf("french", "truefrench", "vff", "vfq", "german", "spanish", "latino", "castellano", "italian", "russian", "hindi", "arabic")

            /** "cam, 3d,  hindi " → its words. */
            fun parse(s: String): List<String> = s.split(',', '،', '\n').map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase(Locale.ROOT) }.take(40)
        }
    }

    data class Prefs(val maxResolution: Int = 1080, val maxSizeGb: Double = 0.0, val torrentOnly: Boolean = false, val taste: Taste = Taste()) {
        /** Whether the user's settings allow [s]: never a camera recording, nothing over a limit. */
        fun fits(s: Stream) = s.quality.source != "CAM" &&
            (maxResolution <= 0 || s.quality.resolution <= maxResolution) &&
            (maxSizeGb <= 0 || s.sizeBytes == null || s.sizeBytes <= maxSizeGb * (1L shl 30)) && taste.allows(s)
    }

    /**
     * Best first: what the settings do not allow goes last (a screen still shows it), dead torrents after
     * live ones, then by quality and the user's preferences, with seeders as the tie-breaker.
     */
    fun rank(streams: List<Stream>, prefs: Prefs): List<Stream> {
        class Ranked(val s: Stream, val fits: Boolean, val score: Int)
        fun seedScore(s: Stream) = when (val n = s.seeders) { null -> 0; 0 -> -400; else -> minOf(60, (Math.log10(n.toDouble() + 1) * 25).toInt()) }
        return streams.asSequence().filter { !prefs.torrentOnly || it.torrent }.distinctBy { it.infoHash?.let { h -> "$h:${it.fileIdx}" } ?: it.url }
            .map { Ranked(it, prefs.fits(it), it.quality.score + seedScore(it) + prefs.taste.bonus(it)) }
            .sortedWith(
                compareByDescending<Ranked> { it.fits }.thenByDescending { if (it.s.seeders == 0) 0 else 1 }
                    .thenByDescending { it.score }.thenByDescending { it.s.seeders ?: 0 }
            ).map { it.s }.toList()
    }

    /** "tt0944947:1:2" for an episode, "tt0133093" for a movie. */
    fun videoId(id: String, season: Int?, episode: Int?) = if (season != null && episode != null) "$id:$season:$episode" else id

    private fun JSONArray?.strings(): List<String> = this?.let { a -> (0 until a.length()).mapNotNull { a.opt(it) as? String } }.orEmpty()
}
