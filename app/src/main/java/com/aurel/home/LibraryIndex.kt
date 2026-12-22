package com.aurel.home

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.security.MessageDigest

/** What the library holds, as Stremio sees it, and the addon's answers. Plain java.io: unit tested. */
object LibraryIndex {
    data class Item(
        val id: String, val type: String, val name: String, val year: Int?, val imdb: String?, val added: Long,
        /** Movie: "" → file. Series: "season:episode" → file. */
        val videos: Map<String, File>,
        /** The title's own folder, directly inside Movies or Shows. */
        val folder: File,
    )

    fun scan(root: File): List<Item> = scan(File(root, OrganizerCore.MOVIES), File(root, OrganizerCore.SHOWS))

    fun scan(dirs: MediaDirs): List<Item> = scan(dirs.movies, dirs.shows)

    /** Which episodes a file in a show's folder holds. */
    fun episodeKeys(f: File): List<String> {
        val p = MediaNameCore.parse(f.name, f.parentFile?.name, f.parentFile?.parentFile?.name)
        val season = p.season ?: Regex("""(?i)season\s*(\d+)""").find(f.parentFile?.name.orEmpty())?.groupValues?.get(1)?.toInt() ?: 1
        return p.episodes.map { SeriesCore.key(season, it) }
    }

    /** Every title on disk, newest first; [keys] can remember what [episodeKeys] said about a file. */
    fun scan(movies: File, shows: File, keys: (File) -> List<String> = ::episodeKeys): List<Item> {
        fun videos(d: File) = d.listFiles { f -> !f.name.startsWith(".") && MediaNameCore.isVideo(f.name) && f.isFile }.orEmpty()
        fun titles(top: File) = top.listFiles { f -> f.isDirectory && !f.name.startsWith(".") }.orEmpty()
        val out = mutableListOf<Item>()
        for (d in titles(movies)) {
            val video = videos(d).maxByOrNull { it.length() } ?: continue
            val (imdb, name, year) = OrganizerCore.readFolder(d.name)
            out += Item(imdb ?: localId("m", d.name), "movie", name, year, imdb, video.lastModified(), mapOf("" to video), d)
        }
        for (d in titles(shows)) {
            val eps = LinkedHashMap<String, File>()
            for (dir in listOf(d) + titles(d)) for (f in videos(dir)) keys(f).forEach { eps.putIfAbsent(it, f) }
            if (eps.isEmpty()) continue
            val (imdb, name, year) = OrganizerCore.readFolder(d.name)
            out += Item(imdb ?: localId("s", d.name), "series", name, year, imdb, eps.values.maxOf { it.lastModified() }, eps, d)
        }
        return out.sortedByDescending { it.added }
    }

    private fun localId(kind: String, folder: String): String {
        val h = MessageDigest.getInstance("SHA-1").digest(folder.toByteArray()).take(6).joinToString("") { "%02x".format(it) }
        return "aurel:$kind:$h"
    }

    fun poster(imdb: String) = "https://images.metahub.space/poster/medium/$imdb/img"
    fun poster(i: Item) = i.imdb?.let(::poster)

    /** The title [id] (or, for a folder without an IMDb id, the one with the same name and year). */
    fun find(items: List<Item>, type: String, id: String, name: String, year: Int?): Item? {
        items.firstOrNull { it.type == type && it.id == id }?.let { return it }
        val want = MediaNameCore.normalize(name)
        return items.firstOrNull { it.type == type && it.imdb == null && want.isNotEmpty() && MediaNameCore.normalize(it.name) == want && (it.year == null || year == null || it.year == year) }
    }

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

    fun subtitles(video: File): List<File> {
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
