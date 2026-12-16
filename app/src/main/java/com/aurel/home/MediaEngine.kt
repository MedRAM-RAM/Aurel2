package com.aurel.home

import android.content.Context
import com.aurel.home.OrganizerCore.Identity
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * Discover and Library: finds titles and streams through Stremio addons, sends the chosen torrent to
 * qBittorrent or aria2, follows it, and files it with the [Organizer] once it finishes. Every download
 * started here is a request (requests.json) that remembers its IMDb id, title, year and episode, so
 * the organizer never has to guess what it is. A background tick (every 10 s) follows the clients;
 * the API serves its snapshot, so polling never waits on the network.
 */
class MediaEngine(private val ctx: Context, private val paths: Paths, private val apps: Apps, private val alpine: Alpine) {
    private val cfg = Config(ctx)
    val stremio = Stremio(paths)
    val organizer = Organizer(paths, cfg, stremio, ::mediaRoot)
    /** The download manager's engine calls (the Downloads screens run them off the UI thread). */
    val downloads by lazy { DownloadHub(apps, alpine, cfg) { File(host(it)) } }
    private val requestsFile = File(paths.root, "requests.json")
    private val reqLock = Any()
    private var ticker: ScheduledExecutorService? = null
    private val scrobbler = Scrobbler(ctx)
    private val work = Executors.newSingleThreadExecutor()
    @Volatile private var snapshot: List<Torrent> = emptyList()
    @Volatile private var clientStates: JSONArray = JSONArray()
    @Volatile private var lastAuto = 0L
    @Volatile private var organizePending = false

    fun start() {
        if (ticker != null) return
        scrobbler.start()
        ticker = Executors.newSingleThreadScheduledExecutor().also {
            it.scheduleWithFixedDelay({ runCatching { tick() }.onFailure { e -> organizer.log.add("Tick failed: ${e.message}") } }, 5, 10, TimeUnit.SECONDS)
        }
    }

    fun stop() {
        scrobbler.stop()
        ticker?.shutdownNow(); ticker = null
        work.shutdownNow()
    }

    /** The host folder Alpine sees as /media: the shared "Media" library of Jellyfin and the torrent clients. */
    fun mediaRoot(): File {
        val app = apps.installed().firstOrNull { it.storageKey == "Media" } ?: apps.catalog.firstOrNull { it.storageKey == "Media" }
        return app?.let { apps.libraryDir(it, cfg, alpine) } ?: File(alpine.root, "media")
    }

    private fun host(guest: String): String {
        val root = mediaRoot()
        return if (guest.startsWith("/media/")) File(root, guest.removePrefix("/media/")).path else guest
    }

    // --- requests -------------------------------------------------------------------------

    private fun loadRequests(): MutableList<JSONObject> = synchronized(reqLock) {
        val arr = runCatching { JSONArray(requestsFile.readText()) }.getOrElse { JSONArray() }
        (0 until arr.length()).mapNotNull(arr::optJSONObject).toMutableList()
    }

    private fun saveRequests(list: List<JSONObject>) = synchronized(reqLock) {
        // Finished and removed requests are kept for a while, as history.
        val keep = list.filter { it.optString("state") in setOf("downloading", "downloaded", "queued") || System.currentTimeMillis() - it.optLong("updated") < 30L * 86_400_000 }.takeLast(300)
        val tmp = File(requestsFile.path + ".tmp"); tmp.writeText(JSONArray(keep).toString())
        if (!tmp.renameTo(requestsFile)) { requestsFile.delete(); tmp.renameTo(requestsFile) }
    }

    private fun updateRequests(block: (MutableList<JSONObject>) -> Unit) = synchronized(reqLock) {
        val list = loadRequests(); block(list); saveRequests(list)
    }

    private fun identity(req: JSONObject) = Identity(
        req.optString("type"), req.optString("name"), req.optInt("year", 0).takeIf { it > 0 }, req.optString("imdb").takeIf { OrganizerCore.IMDB.matches(it) },
        req.optInt("season", -1).takeIf { it >= 0 }, req.optInt("episode", -1).takeIf { it >= 0 }?.let { listOf(it) }.orEmpty(),
    )

    private fun torrentFor(req: JSONObject, list: List<Torrent> = snapshot): Torrent? {
        val hash = req.optString("infoHash").lowercase()
        return list.firstOrNull { it.client == req.optString("client") && ((hash.isNotEmpty() && it.infoHash?.lowercase() == hash) || it.key == req.optString("key")) }
    }

    // --- the tick -------------------------------------------------------------------------

    private fun tick() {
        val clients = TorrentClients.all(apps, alpine)
        val states = JSONArray()
        val all = mutableListOf<Torrent>()
        for (c in clients) {
            val list = runCatching { c.list() }
            states.put(JSONObject().put("id", c.id).put("running", list.isSuccess))
            list.getOrNull()?.let { all += it }
        }
        snapshot = all; clientStates = states
        ServerWidget.refresh(ctx)
        var newlyComplete = false
        updateRequests { reqs ->
            for (req in reqs) {
                val state = req.optString("state")
                if (state !in setOf("downloading", "downloaded")) continue
                val t = torrentFor(req, all) ?: continue
                if (req.has("fileIdx") && !req.optBoolean("selected") && t.hasMetadata) {
                    val client = clients.firstOrNull { it.id == t.client }
                    if (client != null && runCatching { client.selectOnly(t, req.getInt("fileIdx")) }.getOrDefault(false)) req.put("selected", true)
                }
                if (req.optString("key").isEmpty()) req.put("key", t.key)
                if (state == "downloading" && t.complete) {
                    req.put("state", "downloaded").put("updated", System.currentTimeMillis()); newlyComplete = true
                }
            }
        }
        val now = System.currentTimeMillis()
        if (cfg.traktAuto && now - lastTrakt > 10 * 60_000) { lastTrakt = now; work.execute { runCatching { traktTick() } } }
        if (organizePending || (cfg.organizeAuto && (newlyComplete || now - lastAuto > 10 * 60_000))) {
            organizePending = false; lastAuto = now
            organizeNow(false)
        }
    }

    /** Runs the organizer against the current downloads; files subtitles and updates requests afterwards. */
    fun organizeNow(dryRun: Boolean): Organizer.Result {
        val all = snapshot
        val clients = TorrentClients.all(apps, alpine).associateBy { it.id }
        val busy = HashSet<String>()
        for (t in all) {
            if (!t.complete) {
                t.files.forEach { busy += host(it.path) }
                if (!t.hasMetadata && t.name.isNotEmpty()) busy += host("${TorrentClients.SAVE_DIR}/${t.name}")
            } else t.files.filter { !it.selected }.forEach { busy += host(it.path) }
        }
        val reqs = loadRequests()
        val tracked = HashMap<String, Organizer.Tracked>()
        for (req in reqs) {
            if (req.optString("state") !in setOf("downloading", "downloaded")) continue
            val t = torrentFor(req, all) ?: continue
            if (!t.complete) continue
            for (f in t.files.filter { it.selected }) tracked[host(f.path)] = Organizer.Tracked(identity(req), req.getString("id"))
        }
        val takenAway = HashSet<String>()
        val result = organizer.run(dryRun, busy, tracked) { file ->
            // Moving a file a client is seeding would break the torrent: take the torrent away first, keeping its files.
            val t = all.firstOrNull { t -> t.files.any { host(it.path) == file.path } } ?: return@run
            if (takenAway.add(t.client + t.key)) runCatching { clients[t.client]?.remove(t, deleteFiles = false) }
        }
        if (dryRun || result.imported.isEmpty()) return result
        // Requests whose files are all in the library are done.
        val root = mediaRoot()
        val importedSources = result.plans.filter { it.destination in result.imported }.map { File(root, "Downloads/${it.source}").path }.toSet()
        updateRequests { list ->
            for (req in list) {
                if (req.optString("state") !in setOf("downloading", "downloaded")) continue
                val mine = tracked.filter { it.value.requestId == req.getString("id") }.keys
                if (mine.isEmpty() || mine.none { it in importedSources }) continue
                val dests = result.plans.filter { File(root, "Downloads/${it.source}").path in mine && it.destination != null }.map { it.destination }
                req.put("state", "organized").put("updated", System.currentTimeMillis()).put("files", JSONArray(dests))
                if (cfg.removeFinished) torrentFor(req, all)?.let { t ->
                    val client = clients[t.client] ?: return@let
                    val linked = cfg.organizeMethod == "link"
                    runCatching { client.remove(t, deleteFiles = linked) }
                    if (linked && client is Aria2) t.files.forEach { f -> File(host(f.path)).delete() }
                }
            }
        }
        // Subtitles in the wanted languages, for what was filed with an IMDb id.
        if (cfg.subtitleLangs.isNotBlank()) work.execute {
            for (p in result.plans.filter { it.destination in result.imported }) {
                val id = p.identity ?: continue
                val imdb = id.imdb ?: continue
                val videoId = if (id.series) StremioCore.videoId(imdb, id.season, id.episodes.firstOrNull()) else imdb
                runCatching { organizer.fetchSubtitles(File(root, p.destination!!), id.type, videoId) }
            }
        }
        return result
    }

    // --- downloads from Discover -----------------------------------------------------------

    private fun prefs(torrentOnly: Boolean) = StremioCore.Prefs(cfg.streamMaxResolution, cfg.streamMaxSizeGb.toDouble(), torrentOnly)

    private fun startDownload(body: JSONObject, stream: StremioCore.Stream, pack: Boolean): JSONObject {
        val client = TorrentClients.pick(apps, alpine, cfg.torrentClient)
            ?: throw ApiError(409, "Install qBittorrent or aria2 from Modules first")
        if (!client.running()) throw ApiError(409, "${if (client.id == "aria2") "aria2" else "qBittorrent"} isn't running: start the server, then try again")
        val link = stream.magnet() ?: stream.url ?: throw ApiError(400, "This stream has nothing to download")
        if (stream.infoHash == null && client !is Aria2) throw ApiError(409, "Direct links download with aria2 only: install aria2 or pick a torrent")
        val hash = stream.infoHash
        loadRequests().firstOrNull { hash != null && it.optString("infoHash") == hash && it.optString("state") in setOf("downloading", "downloaded") && (pack || !it.has("fileIdx") || it.optInt("fileIdx") == stream.fileIdx) }
            ?.let { throw ApiError(409, "Already downloading: ${it.optString("release")}") }
        val type = body.optString("type")
        val episode = body.optInt("episode", -1).takeIf { it >= 0 && !pack && type == "series" }
        val fileIdx = if (type == "series" && !pack) stream.fileIdx else stream.fileIdx?.takeIf { type == "movie" }
        val key = client.add(link, hash, fileIdx)
        val now = System.currentTimeMillis()
        val req = JSONObject().put("id", now.toString(36) + (hash?.take(6) ?: "")).put("type", type).put("imdb", body.optString("id").substringBefore(':'))
            .put("name", body.optString("name")).put("year", body.optInt("year", 0)).put("poster", body.optString("poster"))
            .put("season", body.optInt("season", -1).takeIf { type == "series" && it >= 0 } ?: JSONObject.NULL)
            .put("episode", episode ?: JSONObject.NULL)
            .put("pack", pack).put("infoHash", hash ?: JSONObject.NULL).put("client", client.id).put("key", key)
            .put("release", stream.release).put("quality", stream.quality.label).put("size", stream.sizeBytes ?: 0)
            .put("addon", stream.addon).put("state", "downloading").put("added", now).put("updated", now)
        if (fileIdx != null) req.put("fileIdx", fileIdx)
        if (client is Aria2 || fileIdx == null) req.put("selected", true)
        updateRequests { it += req }
        organizer.log.add("Downloading ${stream.release} with ${client.id}")
        return req
    }

    /** Finds the best stream for a title (or its season pack) and starts it. */
    private fun quick(b: JSONObject): JSONObject {
        val pack = b.optBoolean("pack")
        val type = b.optString("type"); val id = b.optString("id")
        val videoId = if (type == "series") StremioCore.videoId(id, b.optInt("season", 1), if (pack) 1 else b.optInt("episode", 1)) else id
        val client = TorrentClients.pick(apps, alpine, cfg.torrentClient) ?: throw ApiError(409, "Install qBittorrent or aria2 from Modules first")
        val found = stremio.streams(type, videoId)
        val ranked = StremioCore.rank(found.streams, prefs(client !is Aria2)).filter { !pack || it.seasonPack }
        val best = ranked.firstOrNull { it.seeders != 0 } ?: throw ApiError(404,
            if (found.addons == 0) "No stream addon is installed: add one under Addons" else if (pack) "No season pack found" else "No stream found")
        return startDownload(b, best, pack)
    }

    /** How many downloads are running and their total speed, from the last tick. */
    fun downloadSummary(): Pair<Int, Long> = snapshot.filter { !it.complete }.let { it.size to it.sumOf { t -> t.downSpeed } }

    // --- Trakt -------------------------------------------------------------------------------

    private val trakt get() = Trakt(cfg)

    /** Trending, Coming soon and Recommended as catalogs of a pseudo addon whose address is "trakt:". */
    private fun traktCatalogs(): List<JSONObject> {
        val t = trakt
        if (!cfg.traktShelves || !t.hasClientId) return emptyList()
        return TraktCore.shelves.filter { !it.signedIn || t.connected }.flatMap { s ->
            listOf("movie", "series").map { JSONObject().put("addon", "Trakt").put("url", "trakt:").put("type", it).put("id", s.id).put("name", s.name) }
        }
    }

    private fun traktBrowse(id: String, type: String, skip: Int): Response {
        val path = TraktCore.shelfPath(id, type, skip) ?: return Response.error(404, "No such Trakt list")
        val raw = org.json.JSONArray(trakt.get(path))
        val paged = TraktCore.shelves.first { it.id == id }.paged
        return Response.json(JSONObject().put("results", JSONArray(TraktCore.titles(raw, type).map { it.json() })).put("more", paged && raw.length() >= TraktCore.PAGE))
    }

    private var lastTrakt = 0L

    /** Starts what was added to the Trakt "Download" list: movies as the best stream, shows as the season 1 pack. */
    private fun traktTick() {
        val t = trakt
        val slug = cfg.traktListSlug
        if (!cfg.traktAuto || !t.connected || slug.isEmpty()) return
        val items = TraktCore.titles(JSONArray(t.get("/users/me/lists/$slug/items")), "movie")
        val handled = TraktCore.setFromJson(cfg.traktHandled).toMutableSet()
        val tries = TraktCore.mapFromJson(cfg.traktTries).toMutableMap()
        for (it in TraktCore.due(items, handled, tries)) {
            val body = JSONObject().put("type", it.type).put("id", it.id).put("name", it.name).put("year", it.year ?: 0).put("poster", it.poster.orEmpty())
            if (it.type == "series") body.put("season", 1).put("pack", true)
            try {
                quick(body); handled += it.id
                organizer.log.add("Trakt Download list: started ${it.name}")
            } catch (e: ApiError) {
                when {
                    e.status == 409 && e.message.orEmpty().startsWith("Already") -> handled += it.id
                    e.status == 409 -> {} // no client installed or running yet: try again later without counting
                    else -> tries[it.id] = (tries[it.id] ?: 0) + 1
                }
            } catch (_: Exception) { tries[it.id] = (tries[it.id] ?: 0) + 1 }
        }
        val live = items.map { it.id }.toSet()
        cfg.traktHandled = JSONArray(handled.filter { it in live }).toString()
        cfg.traktTries = JSONObject(tries.filterKeys { it in live }).toString()
    }

    class ApiError(val status: Int, message: String) : Exception(message)

    // --- library addon -------------------------------------------------------------------

    fun addonUrl(): String? {
        if (!cfg.libraryAddon) return null
        val ip = Device(ctx).ips.firstOrNull { !it.contains(':') } ?: return null
        return "http://$ip:${LibraryAddon.PORT}/${cfg.libraryAddonKey}/manifest.json"
    }

    // --- API ----------------------------------------------------------------------------

    fun handle(r: Request, seg: List<String>): Response = try {
        route(r, seg)
    } catch (e: ApiError) {
        Response.error(e.status, e.message ?: "failed")
    } catch (e: IllegalArgumentException) {
        Response.error(400, e.message ?: "invalid request")
    } catch (e: java.io.IOException) {
        Response.error(502, e.message ?: "network error")
    } catch (e: org.json.JSONException) {
        Response.error(502, "Unexpected answer: ${e.message}")
    }

    private fun route(r: Request, seg: List<String>): Response {
        val get = r.method == "GET"; val post = r.method == "POST"
        return when {
            get && seg == listOf("discover", "addons") -> { stremio.ensureDefaults(); Response.json(addonsJson()) }
            post && seg == listOf("discover", "addons") -> { stremio.install(r.json().optString("url")); Response.json(addonsJson()) }
            post && seg.size == 3 && seg[0] == "discover" && seg[1] == "addons" -> {
                val b = r.json(); val url = b.optString("url")
                val ok = when (seg[2]) {
                    "remove" -> stremio.remove(url)
                    "toggle" -> stremio.setEnabled(url, b.optBoolean("enabled"))
                    "move" -> stremio.move(url, b.optBoolean("up"))
                    else -> return Response.error(404, "no such action")
                }
                if (!ok) Response.error(404, "No such addon") else Response.json(addonsJson())
            }
            get && seg == listOf("discover", "catalogs") -> { stremio.ensureDefaults(); Response.json(JSONObject().put("catalogs", JSONArray(stremio.catalogs().map { it.json() } + traktCatalogs()))) }
            get && seg == listOf("discover", "browse") && r.query["url"] == "trakt:" ->
                traktBrowse(r.query["id"].orEmpty(), r.query["type"].orEmpty(), r.query["skip"]?.toIntOrNull() ?: 0)
            get && seg == listOf("discover", "browse") -> {
                val type = r.query["type"].orEmpty().takeIf { it == "movie" || it == "series" } ?: return Response.error(400, "Choose movies or shows")
                val list = stremio.browse(r.query["url"].orEmpty(), type, r.query["id"].orEmpty(), r.query["skip"]?.toIntOrNull() ?: 0, r.query["genre"])
                Response.json(JSONObject().put("results", JSONArray(list.map { it.json() })))
            }
            get && seg == listOf("discover", "search") -> {
                val q = r.query["q"].orEmpty().trim()
                if (q.length !in 1..100) return Response.error(400, "Type what to look for")
                stremio.ensureDefaults()
                val type = r.query["type"]?.takeIf { it == "movie" || it == "series" }
                Response.json(JSONObject().put("results", JSONArray(stremio.search(q, type).map { it.json() }))
                    .put("searchable", stremio.list().any { a -> a.enabled && a.manifest.searchCatalogs.isNotEmpty() }))
            }
            get && seg == listOf("discover", "meta") -> {
                val type = r.query["type"].orEmpty(); val id = r.query["id"].orEmpty()
                val m = stremio.meta(type, id) ?: return Response.error(404, "No addon knows this title")
                Response.json(m.json().put("library", inLibrary(m)))
            }
            get && seg == listOf("discover", "streams") -> streamsJson(r)
            post && seg == listOf("discover", "download") -> {
                val b = r.json()
                val s = b.optJSONObject("stream") ?: return Response.error(400, "Pick a stream")
                val stream = StremioCore.streamFromJson(s) ?: return Response.error(400, "This stream has nothing to download")
                Response.json(startDownload(b, stream, b.optBoolean("pack")))
            }
            post && seg == listOf("discover", "quick") -> Response.json(quick(r.json()))
            get && seg == listOf("library") -> Response.json(libraryJson())
            get && seg == listOf("library", "log") -> Response.json(JSONObject().put("lines", jsonArray(organizer.log.tail(300))))
            post && seg == listOf("library", "organize") -> {
                val dry = r.json().optBoolean("dryRun")
                if (dry) {
                    val res = organizeNow(true)
                    Response.json(JSONObject().put("plans", JSONArray(res.plans.map { p ->
                        JSONObject().put("source", p.source).put("action", p.action.name.lowercase()).put("destination", p.destination ?: JSONObject.NULL)
                            .put("reason", p.reason).put("quality", p.quality.label)
                    })))
                } else {
                    if (organizer.running) return Response.error(409, "Already organizing")
                    organizePending = true
                    ticker?.execute { runCatching { tick() } }
                    Response.ok()
                }
            }
            post && seg == listOf("library", "undo") -> Response.json(JSONObject().put("undone", organizer.undo(r.json().optString("run"))))
            post && seg.size == 3 && seg[0] == "library" && seg[1] == "review" -> {
                val b = r.json()
                val type = b.optString("type").takeIf { it == "movie" || it == "series" } ?: return Response.error(400, "Choose movie or series")
                val name = b.optString("name").trim().takeIf { it.isNotEmpty() } ?: return Response.error(400, "Enter the title")
                val season = b.optInt("season", -1).takeIf { it >= 0 }
                val episode = b.optInt("episode", -1).takeIf { it >= 0 }
                if (type == "series" && (season == null || episode == null)) return Response.error(400, "Enter the season and episode")
                val id = Identity(type, name, b.optInt("year", 0).takeIf { it in 1870..2200 }, b.optString("imdb").takeIf { OrganizerCore.IMDB.matches(it) },
                    season, listOfNotNull(episode))
                val dest = organizer.resolve(seg[2], id, b.optBoolean("replace")) { }
                Response.json(JSONObject().put("destination", dest))
            }
            post && seg.size == 4 && seg[0] == "library" && seg[1] == "review" && seg[3] == "ignore" ->
                if (organizer.ignore(seg[2])) Response.ok() else Response.error(404, "That file is no longer waiting")
            post && seg.size == 4 && seg[0] == "library" && seg[1] == "requests" && seg[3] == "remove" -> removeRequest(seg[2], r.json().optBoolean("deleteFiles"))
            post && seg == listOf("library", "settings") -> saveSettings(r.json())
            else -> Response.error(404, "no such endpoint")
        }
    }

    private fun addonsJson() = JSONObject().put("addons", JSONArray(stremio.list().map { it.json() }))

    private fun streamsJson(r: Request): Response {
        val type = r.query["type"].orEmpty(); val id = r.query["id"].orEmpty()
        if (type !in setOf("movie", "series") || id.isEmpty()) return Response.error(400, "Pick a title")
        val season = r.query["season"]?.toIntOrNull(); val episode = r.query["episode"]?.toIntOrNull()
        val packs = r.query["packs"] == "1"
        val videoId = if (type == "series") StremioCore.videoId(id, season ?: 1, if (packs) 1 else episode ?: 1) else id
        val client = TorrentClients.pick(apps, alpine, cfg.torrentClient)
        val found = stremio.streams(type, videoId)
        val ranked = StremioCore.rank(found.streams, prefs(false)).filter { !packs || it.seasonPack }
        val clientId = client?.id
        return Response.json(JSONObject()
            .put("streams", JSONArray(ranked.take(80).mapIndexed { i, s -> s.json(i).put("downloadable", clientId != null && (s.torrent || clientId == "aria2")) }))
            .put("addons", found.addons).put("failed", JSONArray(found.failed)).put("client", clientId ?: JSONObject.NULL)
            .put("best", ranked.indexOfFirst { s -> s.seeders != 0 && (s.torrent || clientId == "aria2") && s.quality.source != "CAM" }))
    }

    /** What of a title is already in the library: the movie, or the episodes per season. */
    private fun inLibrary(m: StremioCore.Meta): JSONObject {
        val root = mediaRoot()
        val top = File(root, if (m.type == "series") OrganizerCore.SHOWS else OrganizerCore.MOVIES)
        val folder = top.listFiles()?.firstOrNull { OrganizerCore.readFolder(it.name).first == m.id }
            ?: top.listFiles()?.firstOrNull { f -> OrganizerCore.readFolder(f.name).let { (imdb, t, y) -> imdb == null && MediaNameCore.normalize(t) == MediaNameCore.normalize(m.name) && (y == null || m.year == null || y == m.year) } }
            ?: return JSONObject().put("present", false)
        if (m.type != "series") return JSONObject().put("present", folder.listFiles()?.any { MediaNameCore.isVideo(it.name) } == true)
        val eps = JSONArray()
        folder.walkTopDown().maxDepth(2).filter { it.isFile && MediaNameCore.isVideo(it.name) }.forEach { f ->
            val p = MediaNameCore.parse(f.name)
            p.episodes.forEach { e -> eps.put("${p.season ?: 1}:$e") }
        }
        return JSONObject().put("present", eps.length() > 0).put("episodes", eps)
    }

    private fun libraryJson(): JSONObject {
        val snap = snapshot
        val reqs = loadRequests().asReversed().take(100).map { req ->
            val t = torrentFor(req, snap)
            JSONObject(req.toString()).apply {
                remove("key")
                if (t != null) put("progress", if (req.has("fileIdx") && t.files.size > req.optInt("fileIdx")) t.files[req.getInt("fileIdx")].let { f -> if (f.done) 1.0 else t.progress } else t.progress)
                    .put("speed", t.downSpeed).put("eta", t.eta).put("torrentState", t.state)
                else put("torrentState", if (req.optString("state") == "downloading") "missing" else JSONObject.NULL)
            }
        }
        val installed = apps.installed().map { it.id }
        return JSONObject()
            .put("requests", JSONArray(reqs))
            .put("organizer", organizer.stateJson())
            .put("counts", organizer.libraryCounts())
            .put("clients", clientStates)
            .put("hasClient", installed.any { it == "qbittorrent" || it == "aria2" })
            .put("hasJellyfin", "jellyfin" in installed)
            .put("settings", settingsJson())
            .put("addon", JSONObject().put("enabled", cfg.libraryAddon).put("url", addonUrl() ?: JSONObject.NULL))
    }

    private fun settingsJson() = JSONObject()
        .put("organizeMethod", cfg.organizeMethod).put("organizeAuto", cfg.organizeAuto).put("organizeLookup", cfg.organizeLookup)
        .put("removeFinished", cfg.removeFinished).put("subtitleLangs", cfg.subtitleLangs)
        .put("maxResolution", cfg.streamMaxResolution).put("maxSizeGb", cfg.streamMaxSizeGb).put("torrentClient", cfg.torrentClient)

    private fun saveSettings(b: JSONObject): Response {
        if (b.has("organizeMethod")) cfg.organizeMethod = b.getString("organizeMethod").takeIf { it in setOf("link", "move") } ?: return Response.error(400, "Choose link or move")
        if (b.has("organizeAuto")) cfg.organizeAuto = b.getBoolean("organizeAuto")
        if (b.has("organizeLookup")) cfg.organizeLookup = b.getBoolean("organizeLookup")
        if (b.has("removeFinished")) cfg.removeFinished = b.getBoolean("removeFinished")
        if (b.has("subtitleLangs")) {
            val raw = b.getString("subtitleLangs").split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() }
            val codes = raw.map { OrganizerCore.languageCode(it) ?: return Response.error(400, "Unknown language: $it") }.distinct()
            cfg.subtitleLangs = codes.joinToString(",")
        }
        if (b.has("maxResolution")) cfg.streamMaxResolution = b.getInt("maxResolution").takeIf { it in setOf(0, 480, 720, 1080, 2160) } ?: return Response.error(400, "Invalid resolution")
        if (b.has("maxSizeGb")) cfg.streamMaxSizeGb = b.getInt("maxSizeGb").takeIf { it in 0..500 } ?: return Response.error(400, "Use 0–500 GB")
        if (b.has("torrentClient")) cfg.torrentClient = b.getString("torrentClient").takeIf { it in setOf("auto", "qbittorrent", "aria2") } ?: return Response.error(400, "Invalid client")
        return Response.json(settingsJson())
    }

    private fun removeRequest(id: String, deleteFiles: Boolean): Response {
        var found: JSONObject? = null
        updateRequests { list -> list.firstOrNull { it.optString("id") == id }?.let { found = it; it.put("state", "removed").put("updated", System.currentTimeMillis()) } }
        val req = found ?: return Response.error(404, "No such download")
        torrentFor(req)?.let { t ->
            val client = TorrentClients.all(apps, alpine).firstOrNull { it.id == t.client }
            runCatching { client?.remove(t, deleteFiles) }
            if (deleteFiles && client is Aria2) t.files.forEach { f -> File(host(f.path)).delete() }
        }
        return Response.ok()
    }
}
