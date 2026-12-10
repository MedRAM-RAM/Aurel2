package com.aurel.home

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest

/**
 * A Stremio addon for the home network: the organized library (Movies and Shows) in Stremio, played
 * straight from the phone. Titles with an IMDb id also get an "Aurel" stream on their usual Stremio
 * page. The address carries a secret key (http://<phone>:7070/<key>/manifest.json); wrong keys get 404.
 */
class LibraryAddon(private val key: () -> String, private val mediaDirs: () -> MediaDirs) {
    private var http: Http? = null
    @Volatile private var cache: Pair<Long, List<LibraryIndex.Item>>? = null

    val running get() = http != null

    @Synchronized fun start() {
        if (http != null) return
        http = Http(PORT, threads = 8, handler = ::handle).also { it.start() }
    }

    @Synchronized fun stop() { http?.stop(); http = null }

    private fun items(): List<LibraryIndex.Item> {
        cache?.takeIf { System.currentTimeMillis() - it.first < 60_000 }?.let { return it.second }
        return LibraryIndex.scan(mediaDirs()).also { cache = System.currentTimeMillis() to it }
    }

    private fun handle(r: Request): Response {
        val seg = r.path.trim('/').split('/').map { URLDecoder.decode(it, "UTF-8") }
        val k = key()
        if (r.method != "GET" || seg.isEmpty() || k.isEmpty() || !MessageDigest.isEqual(seg[0].toByteArray(), k.toByteArray())) return Response.error(404, "not found")
        val rest = seg.drop(1)
        val host = r.headers["host"]?.takeIf { Regex("""[\w.\-\[\]:]+""").matches(it) } ?: "127.0.0.1:$PORT"
        val base = "http://$host/${URLEncoder.encode(k, "UTF-8")}"
        val out = LibraryIndex.answer(rest, items(), base)
        if (out is File) return FileServe.serve(r, out)
        val json = out as? JSONObject ?: return Response.error(404, "not found")
        return Response.json(json, headers = CORS + ("Cache-Control" to "max-age=60"))
    }

    companion object {
        const val PORT = 7070
        val CORS = mapOf("Access-Control-Allow-Origin" to "*", "Access-Control-Allow-Headers" to "*")
    }
}

/** Sends a file with byte ranges, so players can seek. */
object FileServe {
    private val RANGE = Regex("""bytes=(\d*)-(\d*)""")

    fun serve(r: Request, f: File): Response {
        if (!f.isFile) return Response.error(404, "not found")
        val size = f.length()
        val type = when (MediaNameCore.extension(f.name)) {
            "mp4", "m4v" -> "video/mp4"; "mkv" -> "video/x-matroska"; "webm" -> "video/webm"; "avi" -> "video/x-msvideo"
            "srt" -> "application/x-subrip"; "vtt" -> "text/vtt"; else -> "application/octet-stream"
        }
        val headers = mutableMapOf("Accept-Ranges" to "bytes") + LibraryAddon.CORS
        var start = 0L; var end = size - 1; var status = 200
        val extra = HashMap<String, String>()
        r.headers["range"]?.let { range ->
            val m = RANGE.matchEntire(range.trim()) ?: return@let
            val (a, b) = m.destructured
            when {
                a.isEmpty() && b.isNotEmpty() -> start = maxOf(0, size - b.toLong())
                a.isNotEmpty() -> { start = a.toLong(); if (b.isNotEmpty()) end = minOf(end, b.toLong()) }
                else -> return@let
            }
            if (start > end || start >= size) return Response(416, ByteArray(0), headers = mapOf("Content-Range" to "bytes */$size"))
            status = 206; extra["Content-Range"] = "bytes $start-$end/$size"
        }
        val count = if (size == 0L) 0 else end - start + 1
        return Response(status, ByteArray(0), type, headers + extra, stream = { out ->
            java.io.RandomAccessFile(f, "r").use { raf ->
                raf.seek(start)
                val buf = ByteArray(1 shl 16); var left = count
                while (left > 0) {
                    val n = raf.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                    if (n < 0) break
                    out.write(buf, 0, n); left -= n
                }
            }
        }, length = count)
    }
}

/** What the library holds, as Stremio sees it, and the addon's answers. Plain java.io: unit tested. */
object LibraryIndex {
    data class Item(
        val id: String, val type: String, val name: String, val year: Int?, val imdb: String?, val added: Long,
        /** Movie: "" → file. Series: "season:episode" → file. */
        val videos: Map<String, File>,
    )

    fun scan(root: File): List<Item> = scan(File(root, OrganizerCore.MOVIES), File(root, OrganizerCore.SHOWS))

    fun scan(dirs: MediaDirs): List<Item> = scan(dirs.movies, dirs.shows)

    fun scan(movies: File, shows: File): List<Item> {
        val out = mutableListOf<Item>()
        movies.listFiles { f -> f.isDirectory && !f.name.startsWith(".") }?.forEach { d ->
            val video = d.listFiles { f -> f.isFile && MediaNameCore.isVideo(f.name) && !f.name.startsWith(".") }?.maxByOrNull { it.length() } ?: return@forEach
            val (imdb, name, year) = OrganizerCore.readFolder(d.name)
            out += Item(imdb ?: localId("m", d.name), "movie", name, year, imdb, video.lastModified(), mapOf("" to video))
        }
        shows.listFiles { f -> f.isDirectory && !f.name.startsWith(".") }?.forEach { d ->
            val eps = LinkedHashMap<String, File>()
            d.walkTopDown().maxDepth(2).filter { it.isFile && MediaNameCore.isVideo(it.name) && !it.name.startsWith(".") }.forEach { f ->
                val p = MediaNameCore.parse(f.name, f.parentFile?.name, f.parentFile?.parentFile?.name)
                val season = p.season ?: Regex("""(?i)season\s*(\d+)""").find(f.parentFile?.name.orEmpty())?.groupValues?.get(1)?.toInt() ?: 1
                p.episodes.forEach { e -> eps.putIfAbsent("$season:$e", f) }
            }
            if (eps.isEmpty()) return@forEach
            val (imdb, name, year) = OrganizerCore.readFolder(d.name)
            out += Item(imdb ?: localId("s", d.name), "series", name, year, imdb, eps.values.maxOf { it.lastModified() }, eps)
        }
        return out.sortedByDescending { it.added }
    }

    private fun localId(kind: String, folder: String): String {
        val h = MessageDigest.getInstance("SHA-1").digest(folder.toByteArray()).take(6).joinToString("") { "%02x".format(it) }
        return "aurel:$kind:$h"
    }

    fun poster(i: Item) = i.imdb?.let { "https://images.metahub.space/poster/medium/$it/img" }

    fun manifest(): JSONObject = JSONObject()
        .put("id", "com.aurel.home.library").put("version", "1.0.0").put("name", "Aurel library")
        .put("description", "Movies and shows from your Aurel phone, played from your home network.")
        .put("types", JSONArray(listOf("movie", "series")))
        .put("idPrefixes", JSONArray(listOf("tt", "aurel:")))
        .put("resources", JSONArray(listOf("catalog", "stream", "subtitles",
            JSONObject().put("name", "meta").put("types", JSONArray(listOf("movie", "series"))).put("idPrefixes", JSONArray(listOf("aurel:"))))))
        .put("catalogs", JSONArray(listOf("movie" to "Aurel movies", "series" to "Aurel shows").map { (t, n) ->
            JSONObject().put("type", t).put("id", "aurel-$t").put("name", n)
                .put("extra", JSONArray().put(JSONObject().put("name", "search")).put(JSONObject().put("name", "skip")))
        }))
        .put("behaviorHints", JSONObject().put("configurable", false))

    private fun preview(i: Item) = JSONObject().put("id", i.id).put("type", i.type).put("name", i.name)
        .put("releaseInfo", i.year?.toString() ?: "").put("poster", poster(i) ?: JSONObject.NULL).put("posterShape", "poster")

    private fun extra(s: String?): Map<String, String> = s?.removeSuffix(".json")?.split('&')?.mapNotNull {
        val kv = it.split('=', limit = 2); if (kv.size == 2) kv[0] to kv[1] else null
    }?.toMap().orEmpty()

    /** The answer for a path after the key: a JSON object, a [File] to send, or null for 404. */
    fun answer(rest: List<String>, items: List<Item>, base: String): Any? {
        if (rest == listOf("manifest.json")) return manifest()
        if (rest.size < 3) return null
        val (kind, type) = rest[0] to rest[1]
        val id = rest[2].removeSuffix(".json")
        return when (kind) {
            "catalog" -> {
                if (rest.size == 3 && !rest[2].endsWith(".json")) return null
                val ex = extra(rest.getOrNull(3))
                val q = ex["search"]?.let(MediaNameCore::normalize)
                val list = items.filter { it.type == type && (q == null || MediaNameCore.normalize(it.name).contains(q)) }
                val skip = ex["skip"]?.toIntOrNull() ?: 0
                JSONObject().put("metas", JSONArray(list.drop(skip).take(100).map(::preview)))
            }
            "meta" -> {
                val i = items.firstOrNull { it.id == id && it.type == type } ?: return JSONObject().put("meta", JSONObject.NULL)
                val m = preview(i)
                if (i.type == "series") m.put("videos", JSONArray(i.videos.keys.map { k ->
                    val (s, e) = k.split(':').map(String::toInt)
                    JSONObject().put("id", "${i.id}:$s:$e").put("season", s).put("episode", e).put("title", "Episode $e")
                        .put("released", java.time.Instant.ofEpochMilli(i.videos.getValue(k).lastModified()).toString())
                }.sortedWith(compareBy({ it.getInt("season") }, { it.getInt("episode") }))))
                JSONObject().put("meta", m)
            }
            "stream" -> {
                val f = video(items, type, id) ?: return JSONObject().put("streams", JSONArray())
                val q = MediaNameCore.quality(f.name)
                JSONObject().put("streams", JSONArray().put(JSONObject()
                    .put("name", "Aurel\n" + (q.label.ifEmpty { "Library" }))
                    .put("title", f.name + "\n" + "%.2f GB".format(java.util.Locale.ROOT, f.length() / 1073741824.0))
                    .put("url", "$base/file/${enc(id)}/${enc(f.name)}")
                    .put("behaviorHints", JSONObject().put("notWebReady", MediaNameCore.extension(f.name) != "mp4")
                        .put("bingeGroup", "aurel-library").put("filename", f.name).put("videoSize", f.length()))))
            }
            "subtitles" -> {
                val f = video(items, type, id) ?: return JSONObject().put("subtitles", JSONArray())
                JSONObject().put("subtitles", JSONArray(subtitles(f).mapIndexed { n, s ->
                    JSONObject().put("id", "aurel-$n").put("lang", OrganizerCore.subtitleInfo(s.name, f.name.substringBeforeLast('.')).lang ?: "und")
                        .put("url", "$base/sub/${enc(id)}/$n/${enc(s.name)}")
                }))
            }
            "file" -> video(items, null, rest[1])
            "sub" -> video(items, null, rest[1])?.let { f -> subtitles(f).getOrNull(rest[2].toIntOrNull() ?: -1) }
            else -> null
        }
    }

    private fun subtitles(video: File): List<File> {
        val base = video.name.substringBeforeLast('.')
        return video.parentFile?.listFiles { f -> f.isFile && MediaNameCore.extension(f.name) in setOf("srt", "vtt") && f.name.startsWith(base) }?.sortedBy { it.name }.orEmpty()
    }

    /** "tt123", "tt123:1:2", "aurel:s:abc:1:2" → the file. */
    fun video(items: List<Item>, type: String?, id: String): File? {
        val parts = id.split(':')
        val (itemId, key) = when {
            id.startsWith("aurel:") && parts.size >= 5 -> parts.take(3).joinToString(":") to "${parts[3]}:${parts[4]}"
            id.startsWith("aurel:") -> id to ""
            parts.size >= 3 -> parts[0] to "${parts[1]}:${parts[2]}"
            else -> id to ""
        }
        val item = items.firstOrNull { it.id == itemId && (type == null || it.type == type) } ?: return null
        return item.videos[key]
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}
