package com.aurel.home

import org.json.JSONArray
import org.json.JSONObject

/** The JSON API over [MediaEngine] that the screens call in-process (see [MediaHost.call]). */
internal class MediaRoutes(private val engine: MediaEngine) {
    private val stremio get() = engine.stremio
    private val organizer get() = engine.organizer
    private val cfg get() = engine.cfg

    fun handle(r: Request, seg: List<String>): Response = try {
        route(r, seg)
    } catch (e: MediaEngine.ApiError) {
        Response.error(e.status, e.message ?: "failed")
    } catch (e: Told) {
        Response.error(400, engine.say(e))
    } catch (e: IllegalArgumentException) {
        Response.error(400, e.message ?: "invalid request")
    } catch (e: java.net.UnknownHostException) {
        Response.error(502, engine.tr(R.string.err_offline))
    } catch (e: java.io.IOException) {
        Response.error(502, e.message ?: "network error")
    } catch (e: org.json.JSONException) {
        Response.error(502, "Unexpected answer: ${e.message}")
    }

    private fun kind(s: String?) = s?.takeIf { it == "movie" || it == "series" } ?: throw IllegalArgumentException("Choose movies or shows")
    private fun JSONObject.number(k: String) = optInt(k, -1).takeIf { it >= 0 }

    private fun route(r: Request, seg: List<String>): Response = when (seg.firstOrNull()) {
        "discover" -> discover(r, seg.drop(1))
        "library" -> library(r, seg.drop(1))
        "series" -> engine.series.route(r, seg.drop(1))
        "movies" -> engine.movies.route(r, seg.drop(1))
        "monitored" -> monitored(r, seg.drop(1))
        else -> null
    } ?: Response.error(404, "no such endpoint")

    // --- Discover -------------------------------------------------------------------------------

    private fun addonsJson() = JSONObject().put("addons", JSONArray(stremio.list().map { it.json().put("health", stremio.healthJson(it.url)) }))

    private fun discover(r: Request, seg: List<String>): Response? {
        val get = r.method == "GET"; val post = r.method == "POST"
        return when {
            get && seg == listOf("addons") -> { stremio.ensureDefaults(); Response.json(addonsJson()) }
            post && seg == listOf("addons") -> { stremio.install(r.json().optString("url")); Response.json(addonsJson()) }
            post && seg == listOf("addons", "refresh") -> { stremio.refreshManifests(); Response.json(addonsJson()) }
            post && seg.size == 2 && seg[0] == "addons" -> {
                val b = r.json(); val url = b.optString("url")
                val ok = when (seg[1]) {
                    "remove" -> stremio.remove(url)
                    "toggle" -> stremio.setEnabled(url, b.optBoolean("enabled"))
                    "move" -> stremio.move(url, b.optBoolean("up"))
                    else -> return null
                }
                if (!ok) Response.error(404, "No such addon") else Response.json(addonsJson())
            }
            get && seg == listOf("catalogs") -> { stremio.ensureDefaults(); Response.json(JSONObject().put("catalogs", JSONArray(stremio.catalogs().map { it.json() } + engine.traktCatalogs()))) }
            get && seg == listOf("browse") -> {
                val url = r.query["url"].orEmpty(); val id = r.query["id"].orEmpty()
                val list = engine.browse(url, kind(r.query["type"]), id, r.query["skip"]?.toIntOrNull() ?: 0, r.query["genre"])
                val o = JSONObject().put("results", JSONArray(list.map { it.json() }))
                if (url == MediaEngine.TRAKT) o.put("more", list.isNotEmpty() && TraktCore.shelves.firstOrNull { it.id == id }?.paged == true)
                Response.json(o)
            }
            get && seg == listOf("search") -> {
                val q = r.query["q"].orEmpty().trim()
                if (q.length !in 1..100) return Response.error(400, engine.tr(R.string.discover_search_hint))
                stremio.ensureDefaults()
                val type = r.query["type"]?.takeIf { it == "movie" || it == "series" }
                Response.json(JSONObject().put("results", JSONArray(stremio.search(q, type).map { it.json() }))
                    .put("searchable", stremio.list().any { a -> a.enabled && a.manifest.searchCatalogs.isNotEmpty() }))
            }
            get && seg == listOf("meta") -> {
                val type = r.query["type"].orEmpty(); val id = r.query["id"].orEmpty()
                val m = stremio.meta(type, id) ?: return Response.error(404, engine.tr(R.string.err_no_meta))
                Response.json(m.json())
            }
            get && seg == listOf("streams") -> streams(r)
            post && seg == listOf("download") -> {
                val b = r.json()
                val stream = b.optJSONObject("stream")?.let(StremioCore::streamFromJson) ?: return Response.error(400, engine.tr(R.string.err_nothing_to_download))
                Response.json(engine.startDownload(b, stream, b.optBoolean("pack")))
            }
            post && seg == listOf("quick") -> Response.json(engine.quick(r.json()))
            else -> null
        }
    }

    private fun streams(r: Request): Response {
        val type = kind(r.query["type"]); val id = r.query["id"].orEmpty()
        val packs = r.query["packs"] == "1"
        val videoId = if (type == "series") StremioCore.videoId(id, r.query["season"]?.toIntOrNull() ?: 1, if (packs) 1 else r.query["episode"]?.toIntOrNull() ?: 1) else id
        val clientId = engine.pickClient()?.id
        val rules = engine.rules(type).let { it.copy(packMinSeeders = it.minSeeders) }
        val found = stremio.streams(type, videoId)
        val ranked = StremioCore.rank(found.streams, rules.prefs).filter { !packs || it.seasonPack }
        fun usable(s: StremioCore.Stream) = clientId != null && (s.torrent || clientId == "aria2")
        val fitting = SeriesCore.acceptable(found.streams, rules, emptySet(), packOnly = packs).toSet()
        return Response.json(JSONObject()
            .put("streams", JSONArray(ranked.take(80).mapIndexed { i, s -> s.json(i).put("downloadable", usable(s)).put("fits", s in fitting) }))
            .put("addons", found.addons).put("failed", JSONArray(found.failed)).put("client", clientId ?: JSONObject.NULL)
            .put("best", ranked.indexOfFirst { it.seeders != 0 && usable(it) && it in fitting }))
    }

    // --- movies and shows together ------------------------------------------------------------------

    /** The same answer of both trackers as one: each entry says its type. */
    private fun monitored(r: Request, seg: List<String>): Response? {
        if (r.method == "POST" && seg == listOf("search")) return Response.json(JSONObject().put("queued", engine.movies.searchAll() + engine.series.searchAll()))
        if (r.method != "GET" || seg.size != 1) return null
        val parts = listOf("movie" to engine.movies, "series" to engine.series).map { (type, t) ->
            val answer = t.route(r, seg).takeIf { it.status == 200 } ?: return null
            type to JSONObject(String(answer.body))
        }
        val out = JSONObject()
        for ((type, o) in parts) for (k in o.keys()) {
            val v = o.get(k)
            if (v is JSONArray) { val all = out.array(k); v.objects().forEach { all.put(it.put("type", type)) } } else if (!out.has(k)) out.put(k, v)
        }
        SORT[seg[0]]?.let { (list, by) -> out.put(list, JSONArray(out.objects(list).sortedWith(by))) }
        return Response.json(out)
    }

    // --- library ----------------------------------------------------------------------------------

    private fun library(r: Request, seg: List<String>): Response? {
        val get = r.method == "GET"; val post = r.method == "POST"
        return when {
            get && seg.isEmpty() -> Response.json(libraryJson())
            get && seg == listOf("item") -> Response.json(itemJson(kind(r.query["type"]), r.query["id"].orEmpty(), r.query["name"].orEmpty(), r.query["year"]?.toIntOrNull()?.takeIf { it > 0 }))
            get && seg == listOf("known") -> Response.json(JSONObject()
                .put("have", jsonArray(engine.library.items().mapNotNull { it.imdb }))
                .put("monitored", jsonArray(engine.movies.ids() + engine.series.ids())))
            get && seg == listOf("log") -> Response.json(JSONObject().put("lines", jsonArray(organizer.log.tail(300))))
            post && seg == listOf("organize") -> {
                if (r.json().optBoolean("dryRun")) return Response.json(JSONObject().put("plans", JSONArray(engine.organizeNow(true).plans.map { p ->
                    JSONObject().put("source", p.source).put("action", p.action.name.lowercase()).put("destination", p.destination ?: JSONObject.NULL)
                        .put("reason", p.reason).put("quality", p.quality.label)
                })))
                if (organizer.running) Response.error(409, engine.tr(R.string.err_organizing))
                else if (engine.organizeSoon()) Response.ok() else Response.error(409, engine.tr(R.string.err_server_off))
            }
            post && seg == listOf("undo") -> Response.json(JSONObject().put("undone", organizer.undo(r.json().optString("run")).also { engine.library.changed() }))
            post && seg.size == 2 && seg[0] == "review" -> {
                val b = r.json(); val id = identity(b)
                if (id.series && (id.season == null || id.episodes.isEmpty())) return Response.error(400, "Enter the season and episode")
                Response.json(JSONObject().put("destination", engine.resolveReview(seg[1], id, b.optBoolean("replace"))))
            }
            post && seg.size == 3 && seg[0] == "review" && seg[2] == "ignore" ->
                if (engine.ignoreReview(seg[1])) Response.ok() else throw Told(R.string.err_not_waiting)
            post && seg == listOf("delete") -> r.json().let { b ->
                Response.json(JSONObject().put("freed", engine.deleteFromLibrary(kind(b.optString("type")), b.optString("id"), b.number("season"), b.number("episode"))))
            }
            post && seg == listOf("rematch") -> r.json().let { b -> Response.json(JSONObject().put("folder", engine.rematch(kind(b.optString("type")), b.optString("id"), identity(b.getJSONObject("to"))))) }
            post && seg == listOf("subtitles") -> r.json().let { b ->
                val (videos, lacking) = engine.findSubtitles(kind(b.optString("type")), b.optString("id"), b.number("season"), b.number("episode"))
                Response.json(JSONObject().put("videos", videos).put("lacking", lacking))
            }
            else -> null
        }
    }

    private fun identity(b: JSONObject) = OrganizerCore.Identity(
        kind(b.optString("type")), b.optString("name").trim().ifEmpty { throw Told(R.string.lib_title_missing) }, b.optInt("year", 0).takeIf { it in 1870..2200 },
        b.optString("imdb").takeIf { OrganizerCore.IMDB.matches(it) }, b.number("season"), listOfNotNull(b.number("episode")),
    )

    /** What the library holds of one title, file by file. */
    private fun itemJson(type: String, id: String, name: String, year: Int?): JSONObject {
        val item = engine.library.find(type, id, name, year) ?: return JSONObject().put("present", false)
        val files = item.videos.entries.groupBy({ it.value }, { it.key }).map { (f, keys) ->
            val key = keys.first()
            JSONObject().put("path", f.path).put("name", f.name).put("size", f.length())
                // Files are filed under clean names: what they were is on record.
                .put("quality", MediaNameCore.quality(f.name).label.ifEmpty { engine.organizer.quality(f)?.let(MediaNameCore.Quality::labelOf).orEmpty() })
                .put("keys", jsonArray(keys)).put("season", key.substringBefore(':').toIntOrNull() ?: JSONObject.NULL).put("episode", key.substringAfter(':', "").toIntOrNull() ?: JSONObject.NULL)
                .put("subs", jsonArray(LibraryIndex.subtitles(f).mapNotNull { OrganizerCore.subtitleInfo(it.name, f.name.substringBeforeLast('.')).lang }.distinct()))
        }
        return JSONObject().put("present", true).put("id", item.id).put("name", item.name).put("year", item.year ?: 0).put("folder", item.folder.name)
            .put("size", files.sumOf { it.getLong("size") }).put("files", JSONArray(files.sortedWith(compareBy({ it.optInt("season") }, { it.optInt("episode") }, { it.getString("name") }))))
    }

    private fun libraryJson(): JSONObject {
        val snap = engine.snapshot
        val reqs = engine.requestsSnapshot().asReversed().take(100).map { req ->
            val t = engine.torrentFor(req, snap)
            JSONObject(req.toString()).apply {
                remove("key")
                if (t != null) put("progress", if (req.has("fileIdx") && t.files.size > req.optInt("fileIdx")) t.files[req.getInt("fileIdx")].let { f -> if (f.done) 1.0 else t.progress } else t.progress)
                    .put("speed", t.downSpeed).put("eta", t.eta).put("torrentState", t.state)
                else put("torrentState", if (req.optString("state") == "downloading") "missing" else JSONObject.NULL)
            }
        }
        val installed = engine.apps.installed().map { it.id }
        return JSONObject()
            .put("requests", JSONArray(reqs))
            .put("organizer", organizer.stateJson())
            .put("counts", organizer.libraryCounts())
            .put("clients", engine.clientStates)
            .put("hasClient", installed.any { it == "qbittorrent" || it == "aria2" })
            .put("hasJellyfin", "jellyfin" in installed)
            .put("hold", engine.holdReason ?: JSONObject.NULL)
    }

    private companion object {
        val SORT = mapOf<String, Pair<String, Comparator<JSONObject>>>(
            "calendar" to ("entries" to compareBy({ it.optLong("released") }, { it.optString("name") }, { it.optInt("season") }, { it.optInt("episode") })),
            "wanted" to ("wanted" to compareBy({ it.optString("name") }, { it.optInt("season") }, { it.optInt("episode") })),
            "history" to ("history" to compareByDescending { it.optLong("updated") }),
            "list" to ("items" to compareBy { it.optString("name").lowercase() }),
        )
    }
}
