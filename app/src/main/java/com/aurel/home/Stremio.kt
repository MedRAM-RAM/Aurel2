package com.aurel.home

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The Stremio addons the user installed: Cinemeta finds titles and episodes, stream addons find
 * torrents for them, subtitle addons find subtitles. Kept in addons.json, in the order the user set.
 * Every request is made on the user's behalf (a search, a download, an import): nothing is polled.
 */
class Stremio(private val paths: Paths) {
    data class Addon(val url: String, val manifest: StremioCore.Manifest, val raw: JSONObject, val enabled: Boolean) {
        fun json(): JSONObject = JSONObject().put("url", url).put("id", manifest.id).put("name", manifest.name)
            .put("version", manifest.version).put("description", manifest.description).put("logo", manifest.logo ?: JSONObject.NULL)
            .put("types", JSONArray(manifest.types)).put("resources", JSONArray(manifest.summary())).put("enabled", enabled)
            .put("kinds", JSONArray(manifest.kinds)).put("catalogs", JSONArray(manifest.catalogs.map { it.name }.distinct()))
    }

    private val file = File(paths.root, "addons.json")
    private val pool = Executors.newFixedThreadPool(6)

    @Synchronized fun list(): List<Addon> {
        if (!file.isFile) return emptyList()
        val arr = runCatching { JSONArray(file.readText()) }.getOrElse { return emptyList() }
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            runCatching { Addon(o.getString("url"), StremioCore.parseManifest(o.getJSONObject("manifest")), o.getJSONObject("manifest"), o.optBoolean("enabled", true)) }.getOrNull()
        }
    }

    @Synchronized private fun save(list: List<Addon>) {
        val arr = JSONArray(list.map { JSONObject().put("url", it.url).put("manifest", it.raw).put("enabled", it.enabled) })
        val tmp = File(file.path + ".tmp")
        tmp.writeText(arr.toString())
        if (!tmp.renameTo(file)) { file.delete(); check(tmp.renameTo(file)) { "Could not save the addon list" } }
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
        val url = StremioCore.normalizeUrl(input) ?: throw IllegalArgumentException("Paste the addon's manifest link (https://…/manifest.json)")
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

    /** Searches every catalog that takes a search, movies and series, in parallel. */
    fun search(query: String, type: String?): List<StremioCore.MetaPreview> {
        val jobs = active().flatMap { a ->
            a.manifest.searchCatalogs.filter { type == null || it.type == type }.filter { it.type == "movie" || it.type == "series" }
                .map { c -> Callable { StremioCore.parseMetas(getJson(StremioCore.resourceUrl(a.url, "catalog", c.type, c.id, mapOf("search" to query)))).map { it.copy(type = it.type.ifEmpty { c.type }) } } }
        }
        val results = gather(jobs, 12)
        // Several addons often return the same titles: keep the first (the user's order).
        return results.flatten().distinctBy { it.type + ":" + it.id }.take(60)
    }

    data class CatalogRef(val addon: String, val url: String, val catalog: StremioCore.Catalog) {
        fun json() = JSONObject().put("addon", addon).put("url", url).put("type", catalog.type).put("id", catalog.id).put("name", catalog.name)
            .put("genres", JSONArray(catalog.genres)).put("genreRequired", catalog.genreRequired)
    }

    /** The catalogs of the enabled addons that can be browsed without asking for anything. */
    fun catalogs(): List<CatalogRef> = active().flatMap { a -> a.manifest.catalogs.filter { it.browsable }.map { CatalogRef(a.manifest.name, a.url, it) } }

    /** One page (about 100 titles) of a catalog, from [skip]. */
    fun browse(addonUrl: String, type: String, id: String, skip: Int, genre: String?): List<StremioCore.MetaPreview> {
        require(active().any { it.url == addonUrl }) { "That addon is off" }
        val extra = linkedMapOf<String, String>()
        if (!genre.isNullOrEmpty()) extra["genre"] = genre
        if (skip > 0) extra["skip"] = skip.toString()
        return StremioCore.parseMetas(getJson(StremioCore.resourceUrl(addonUrl, "catalog", type, id, extra))).map { it.copy(type = it.type.ifEmpty { type }) }
    }

    /** A title's details; [fresh] skips the 30-minute cache (the series tracker reads episode lists that way). */
    fun meta(type: String, id: String, fresh: Boolean = false): StremioCore.Meta? {
        if (!fresh) cachedMeta(type, id)?.let { return it }
        for (a in active().filter { it.manifest.supports("meta", type, id) }) {
            val m = runCatching { StremioCore.parseMeta(getJson(StremioCore.resourceUrl(a.url, "meta", type, id))) }.getOrNull() ?: continue
            synchronized(metaCache) { metaCache["$type:$id"] = System.currentTimeMillis() to m; if (metaCache.size > 200) metaCache.clear() }
            return m
        }
        return null
    }

    private val metaCache = HashMap<String, Pair<Long, StremioCore.Meta>>()
    private fun cachedMeta(type: String, id: String) = synchronized(metaCache) {
        metaCache["$type:$id"]?.takeIf { System.currentTimeMillis() - it.first < 30 * 60_000 }?.second
    }

    data class StreamResult(val streams: List<StremioCore.Stream>, val addons: Int, val failed: List<String>)

    /** Streams from every stream addon that answers for [videoId], in parallel. */
    fun streams(type: String, videoId: String): StreamResult {
        val addons = active().filter { it.manifest.supports("stream", type, videoId) }
        val failed = java.util.Collections.synchronizedList(mutableListOf<String>())
        val jobs = addons.map { a ->
            Callable {
                runCatching { StremioCore.parseStreams(getJson(StremioCore.resourceUrl(a.url, "stream", type, videoId), timeoutMs = 20_000), a.manifest.name) }
                    .getOrElse { failed.add(a.manifest.name); emptyList() }
            }
        }
        return StreamResult(gather(jobs, 25).flatten(), addons.size, failed.toList())
    }

    data class Subtitle(val url: String, val lang: String)

    fun subtitles(type: String, videoId: String, extra: Map<String, String>): List<Subtitle> {
        val jobs = active().filter { it.manifest.supports("subtitles", type, videoId) }.map { a ->
            Callable {
                val o = getJson(StremioCore.resourceUrl(a.url, "subtitles", type, videoId, extra))
                val arr = o.optJSONArray("subtitles") ?: JSONArray()
                (0 until arr.length()).mapNotNull { i ->
                    val s = arr.optJSONObject(i) ?: return@mapNotNull null
                    val url = s.optString("url").takeIf { it.startsWith("https://") || it.startsWith("http://") } ?: return@mapNotNull null
                    Subtitle(url, s.optString("lang"))
                }
            }
        }
        return gather(jobs, 15).flatten()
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

    private fun <T> gather(jobs: List<Callable<T>>, timeoutSec: Long): List<T> {
        if (jobs.isEmpty()) return emptyList()
        val futures = jobs.map { pool.submit(it) }
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSec)
        return futures.mapNotNull { f ->
            runCatching { f.get(maxOf(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS) }.getOrElse { f.cancel(true); null }
        }
    }

    fun shutdown() = pool.shutdownNow()

    companion object {
        val DEFAULTS = listOf("https://v3-cinemeta.strem.io", "https://opensubtitles-v3.strem.io")
        const val CINEMETA = "https://v3-cinemeta.strem.io"

        fun getJson(url: String, timeoutMs: Int = 12_000): JSONObject = JSONObject(String(get(url, timeoutMs, 4 shl 20), Charsets.UTF_8))

        /** A GET with a size cap; follows redirects within http(s). */
        fun get(url: String, timeoutMs: Int = 12_000, max: Int = 4 shl 20): ByteArray {
            var target = URL(url)
            repeat(5) {
                require(target.protocol == "https" || target.protocol == "http") { "Only http and https addons are supported" }
                val c = target.openConnection() as HttpURLConnection
                c.connectTimeout = timeoutMs; c.readTimeout = timeoutMs; c.instanceFollowRedirects = false
                c.setRequestProperty("User-Agent", "Aurel")
                c.setRequestProperty("Accept", "application/json, */*")
                try {
                    val code = c.responseCode
                    if (code in 300..399) { target = URL(target, c.getHeaderField("Location") ?: throw IOException("Bad redirect")); return@repeat }
                    if (code != 200) throw IOException("$code from ${target.host}")
                    val input = if ("gzip".equals(c.contentEncoding, true)) java.util.zip.GZIPInputStream(c.inputStream) else c.inputStream
                    input.use { s ->
                        val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(16384)
                        while (true) { val n = s.read(buf); if (n < 0) break; out.write(buf, 0, n); if (out.size() > max) throw IOException("Answer too large from ${target.host}") }
                        return out.toByteArray()
                    }
                } finally { c.disconnect() }
            }
            throw IOException("Too many redirects")
        }
    }
}
