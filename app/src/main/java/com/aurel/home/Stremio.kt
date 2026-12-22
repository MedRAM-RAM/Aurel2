package com.aurel.home

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Callable

/**
 * The Stremio addons the user installed: Cinemeta finds titles and episodes, stream addons find
 * torrents for them, subtitle addons find subtitles. Kept in addons.json, in the order the user set.
 * Requests go through one [AddonPool]: in parallel, never the same one twice at a time, with answers kept
 * for a while and an addon that keeps failing left alone.
 */
class Stremio(private val paths: Paths) {
    data class Addon(val url: String, val manifest: StremioCore.Manifest, val raw: JSONObject, val enabled: Boolean) {
        fun json(): JSONObject = JSONObject().put("url", url).put("id", manifest.id).put("name", manifest.name)
            .put("version", manifest.version).put("description", manifest.description).put("logo", manifest.logo ?: JSONObject.NULL)
            .put("types", JSONArray(manifest.types)).put("resources", JSONArray(manifest.summary())).put("enabled", enabled)
            .put("kinds", JSONArray(manifest.kinds)).put("catalogs", JSONArray(manifest.catalogs.map { it.name }.distinct()))
            .put("configure", if (manifest.configurable) "$url/configure" else JSONObject.NULL)
    }

    private val store = JsonFile.of(File(paths.root, "addons.json"))
    @Volatile private var parsed: Pair<JSONObject, List<Addon>>? = null

    fun list(): List<Addon> {
        val state = store.peek()
        parsed?.takeIf { it.first === state }?.let { return it.second }
        return state.objects(JsonFile.ITEMS).mapNotNull { o ->
            runCatching { Addon(o.getString("url"), StremioCore.parseManifest(o.getJSONObject("manifest")), o.getJSONObject("manifest"), o.optBoolean("enabled", true)) }.getOrNull()
        }.also { parsed = state to it }
    }

    @Synchronized private fun save(list: List<Addon>) = store.save(JSONObject().put(JsonFile.ITEMS,
        JSONArray(list.map { JSONObject().put("url", it.url).put("manifest", it.raw).put("enabled", it.enabled) })))

    fun hasStreams(): Boolean = active().any { "sources" in it.manifest.kinds }

    /** How each addon has been answering, for the addons screen. */
    fun healthJson(url: String): JSONObject = pool.health(url).let { h ->
        JSONObject().put("ms", h.ms).put("fails", h.fails).put("error", h.error ?: JSONObject.NULL).put("resting", !pool.rested(url))
    }

    /** Reads every addon's manifest again, for new catalogs and changed addresses; one that can't be read stays as it is. */
    fun refreshManifests() {
        val fresh = list().mapNotNull { a -> runCatching { getJson("${a.url}/manifest.json").let { Triple(a.url, StremioCore.parseManifest(it), it) } }.getOrNull() }
        synchronized(this) {
            save(list().map { a -> fresh.firstOrNull { it.first == a.url }?.let { (_, m, raw) -> a.copy(manifest = m, raw = raw) } ?: a })
        }
    }

    /** True once the defaults were offered, so an addon the user removes stays removed. */
    private val seeded = File(paths.root, ".addons-seeded")

    /** Cinemeta (titles) and OpenSubtitles (subtitles), Stremio's own addons, on first use. */
    fun ensureDefaults() {
        if (seeded.exists()) return
        for (url in DEFAULTS) runCatching { install(url) }
        if (list().isNotEmpty()) seeded.createNewFile()
    }

    /** Fetches the manifest and adds the addon, or refreshes it if it is already there. */
    fun install(input: String): Addon {
        val url = StremioCore.normalizeUrl(input) ?: throw Told(R.string.err_addon_link)
        val raw = getJson("$url/manifest.json")
        val manifest = StremioCore.parseManifest(raw)
        synchronized(this) {
            val list = list()
            val addon = Addon(url, manifest, raw, list.firstOrNull { it.url == url }?.enabled ?: true)
            save(if (list.any { it.url == url }) list.map { if (it.url == url) addon else it } else list + addon)
            return addon
        }
    }

    @Synchronized fun remove(url: String): Boolean {
        val list = list(); if (list.none { it.url == url }) return false
        save(list.filter { it.url != url }); return true
    }

    @Synchronized fun setEnabled(url: String, on: Boolean): Boolean {
        val list = list(); if (list.none { it.url == url }) return false
        save(list.map { if (it.url == url) it.copy(enabled = on) else it }); return true
    }

    @Synchronized fun move(url: String, up: Boolean): Boolean {
        val list = list().toMutableList(); val i = list.indexOfFirst { it.url == url }
        val j = if (up) i - 1 else i + 1
        if (i < 0 || j !in list.indices) return false
        list.add(j, list.removeAt(i)); save(list); return true
    }

    private fun active() = list().filter { it.enabled }

    /** One resource of [a]; [keepMs] is how long the answer is good when the addon does not say. 404 means "nothing for this title". */
    private fun <T : Any> ask(a: Addon, resource: String, type: String, id: String, extra: Map<String, String> = emptyMap(), keepMs: Long, timeoutMs: Int = 12_000,
                              fresh: Boolean = false, read: (JSONObject) -> T): T =
        StremioCore.resourceUrl(a.url, resource, type, id, extra).let { url ->
            pool.answer(url, fresh) {
                val o = pool.ask(a.url) { try { getJson(url, timeoutMs, cache = !fresh && (resource == "catalog" || resource == "meta")) } catch (e: HttpError) { if (e.code == 404) JSONObject() else throw e } }
                val said = o.optLong("cacheMaxAge", -1) * 1000
                val value = read(o)
                // Nothing found is asked again soon; an addon's own figure counts within reason.
                value to if (value is Collection<*> && value.isEmpty()) minOf(keepMs, 60_000L) else if (said >= 0) said.coerceIn(minOf(keepMs, 60_000L), 6 * 3_600_000L) else keepMs
            }
        }

    /** The addons to ask: with [background] without those that keep failing, unless that leaves none. */
    private fun answering(list: List<Addon>, background: Boolean) = if (!background) list else list.filter { pool.rested(it.url) }

    /** Searches every catalog that takes a search, movies and series, in parallel. Throws when none could be reached. */
    fun search(query: String, type: String?): List<StremioCore.MetaPreview> {
        val jobs = active().flatMap { a ->
            a.manifest.searchCatalogs.filter { type == null || it.type == type }.filter { it.type == "movie" || it.type == "series" }
                .map { c -> Callable { ask(a, "catalog", c.type, c.id, mapOf("search" to query), keepMs = 10 * 60_000) { StremioCore.parseMetas(it) }.map { it.copy(type = it.type.ifEmpty { c.type }) } } }
        }
        // A slow addon does not hold up the others: after four seconds what is there is shown.
        val results = pool.all(jobs, 12_000, softMs = 4_000) { r -> r.sumOf { it.size } >= 10 }
        if (results.isNotEmpty() && results.all { it.isFailure }) results.first().getOrThrow()
        // Several addons often return the same titles: keep the first (the user's order).
        return results.flatMap { it.getOrDefault(emptyList()) }.distinctBy { it.type + ":" + it.id }.take(60)
    }

    data class CatalogRef(val addon: String, val url: String, val catalog: StremioCore.Catalog) {
        fun json() = JSONObject().put("addon", addon).put("url", url).put("type", catalog.type).put("id", catalog.id).put("name", catalog.name)
            .put("genres", JSONArray(catalog.genres)).put("genreRequired", catalog.genreRequired)
    }

    /** The catalogs of the enabled addons that can be browsed without asking for anything. */
    fun catalogs(): List<CatalogRef> = active().flatMap { a -> a.manifest.catalogs.filter { it.browsable }.map { CatalogRef(a.manifest.name, a.url, it) } }

    /** One page (about 100 titles) of a catalog, from [skip]. */
    fun browse(addonUrl: String, type: String, id: String, skip: Int, genre: String?): List<StremioCore.MetaPreview> {
        val a = active().firstOrNull { it.url == addonUrl } ?: throw Told(R.string.err_addon_off)
        val extra = linkedMapOf<String, String>()
        if (!genre.isNullOrEmpty()) extra["genre"] = genre
        if (skip > 0) extra["skip"] = skip.toString()
        return ask(a, "catalog", type, id, extra, keepMs = 30 * 60_000) { StremioCore.parseMetas(it) }.map { it.copy(type = it.type.ifEmpty { type }) }
    }

    /** The last details of each title, however old: shown when no addon can be reached. */
    private val lastMeta = object : LinkedHashMap<String, StremioCore.Meta>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, StremioCore.Meta>?) = size > 200
    }

    /** A title's details from the first addon that has them; [fresh] skips the kept ones (the trackers read episode lists that way). */
    fun meta(type: String, id: String, fresh: Boolean = false): StremioCore.Meta? {
        var error: Throwable? = null
        for (a in active().filter { it.manifest.supports("meta", type, id) }.sortedBy { !pool.rested(it.url) }) {
            val m = runCatching { ask(a, "meta", type, id, keepMs = 30 * 60_000, fresh = fresh) { java.util.Optional.ofNullable(StremioCore.parseMeta(it)) } }
                .onFailure { error = it }.getOrNull()?.orElse(null) ?: continue
            synchronized(lastMeta) { lastMeta["$type:$id"] = m }
            return m
        }
        error?.let { e -> if (fresh) throw e else synchronized(lastMeta) { lastMeta["$type:$id"] }?.let { return it } ?: throw e }
        return null
    }

    data class StreamResult(val streams: List<StremioCore.Stream>, val addons: Int, val failed: List<String>)

    /**
     * Streams from every stream addon that answers for [videoId], in parallel. A screen gets what is there after
     * eight seconds; the trackers ([background]) wait for all of them, but skip the ones that keep failing.
     */
    fun streams(type: String, videoId: String, background: Boolean = false): StreamResult {
        val all = active().filter { it.manifest.supports("stream", type, videoId) }
        val asked = answering(all, background)
        val results = pool.all(asked.map { a ->
            Callable { ask(a, "stream", type, videoId, keepMs = 5 * 60_000, timeoutMs = 20_000) { StremioCore.parseStreams(it, a.manifest.name) } }
        }, 25_000, softMs = if (background) 25_000 else 8_000) { r -> r.sumOf { it.size } > 0 }
        val failed = all.filter { it !in asked } + asked.filterIndexed { i, _ -> results[i].isFailure }
        return StreamResult(results.flatMap { it.getOrDefault(emptyList()) }, all.size, failed.map { it.manifest.name })
    }

    data class Subtitle(val url: String, val lang: String)

    /** Subtitles from every subtitle addon. Throws when none could be reached. */
    fun subtitles(type: String, videoId: String, extra: Map<String, String>): List<Subtitle> {
        val results = pool.all(answering(active().filter { it.manifest.supports("subtitles", type, videoId) }, background = true).map { a ->
            Callable {
                ask(a, "subtitles", type, videoId, extra, keepMs = 10 * 60_000) { o ->
                    o.objects("subtitles").mapNotNull { s -> s.optString("url").takeIf { it.startsWith("https://") || it.startsWith("http://") }?.let { Subtitle(it, s.optString("lang")) } }
                }
            }
        }, 15_000)
        if (results.isNotEmpty() && results.all { it.isFailure }) results.first().getOrThrow()
        return results.flatMap { it.getOrDefault(emptyList()) }
    }

    /** The user's TMDB key, if any: tried before Cinemeta. */
    @Volatile var tmdbKey: () -> String = { "" }

    /** Finds the IMDb entry for a title read from a file name: same normalized title, year within one. TMDB first when there is a key. */
    fun identify(name: String, year: Int?, type: String): StremioCore.MetaPreview? {
        val key = tmdbKey()
        if (key.isNotBlank()) runCatching { Tmdb.identify(key, name, year, type) }.getOrNull()?.let { return it }
        val want = MediaNameCore.normalize(name)
        val hits = runCatching { search(if (year != null) "$name $year" else name, type) }.getOrDefault(emptyList())
            .ifEmpty { if (year != null) runCatching { search(name, type) }.getOrDefault(emptyList()) else emptyList() }
        return hits.filter { it.type == type && it.id.startsWith("tt") && MediaNameCore.normalize(it.name) == want }
            .firstOrNull { year == null || it.year == null || kotlin.math.abs(it.year - year) <= 1 }
    }

    class HttpError(val code: Int, host: String) : IOException("$code from $host")

    companion object {
        /** Posters and catalogs stay on the phone between visits, as long as the sites that sent them allow. */
        fun keepCopies(ctx: android.content.Context) {
            if (android.net.http.HttpResponseCache.getInstalled() == null)
                runCatching { android.net.http.HttpResponseCache.install(File(ctx.cacheDir, "http"), 80L shl 20) }
        }

        /** Shared by every engine of the process, so a screen and the server know the same answers. */
        private val pool = AddonPool()

        fun forgive() = pool.forgive()

        val DEFAULTS = listOf("https://v3-cinemeta.strem.io", "https://opensubtitles-v3.strem.io")

        fun getJson(url: String, timeoutMs: Int = 12_000, cache: Boolean = false): JSONObject = JSONObject(String(get(url, timeoutMs, 4 shl 20, cache), Charsets.UTF_8))

        /** A GET with a size cap; follows redirects within http(s). With [cache] the phone's own copy serves for as long as the site allows. */
        fun get(url: String, timeoutMs: Int = 12_000, max: Int = 4 shl 20, cache: Boolean = false): ByteArray {
            var target = URL(url)
            repeat(5) {
                require(target.protocol == "https" || target.protocol == "http") { "Only http and https addons are supported" }
                val c = target.openConnection() as HttpURLConnection
                c.connectTimeout = minOf(timeoutMs, 10_000); c.readTimeout = timeoutMs; c.instanceFollowRedirects = false; c.useCaches = cache
                c.setRequestProperty("User-Agent", "Aurel")
                c.setRequestProperty("Accept", "application/json, */*")
                // A connection whose answer was read to the end is used again for the next request: closing it would cost a new handshake.
                var done = false
                try {
                    val code = c.responseCode
                    if (code in 300..399) { target = URL(target, c.getHeaderField("Location") ?: throw IOException("Bad redirect")); return@repeat }
                    if (code != 200) throw HttpError(code, target.host)
                    val input = if ("gzip".equals(c.contentEncoding, true)) java.util.zip.GZIPInputStream(c.inputStream) else c.inputStream
                    input.use { s ->
                        val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(16384)
                        while (true) { val n = s.read(buf); if (n < 0) break; out.write(buf, 0, n); if (out.size() > max) throw IOException("Answer too large from ${target.host}") }
                        done = true
                        return out.toByteArray()
                    }
                } finally { if (!done) c.disconnect() }
            }
            throw IOException("Too many redirects")
        }
    }
}
