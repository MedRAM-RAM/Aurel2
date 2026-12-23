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
 * the API ([MediaRoutes]) serves its snapshot, so a screen never waits on the network for it.
 */
class MediaEngine(private val ctx: Context, private val paths: Paths, internal val apps: Apps, internal val alpine: Alpine) {
    internal val cfg = Config(ctx)
    val stremio = Stremio(paths)
    private val folders = MediaFolders(ctx, cfg, alpine)
    val library = Library(::mediaDirs)
    val organizer = Organizer(paths, cfg, stremio, ::mediaDirs)
    /** Monitored series and movies: they find and download what is missing on their own. */
    val series = SeriesTracker(this, cfg, stremio, organizer, paths)
    val movies = MovieTracker(this, cfg, stremio, organizer, paths)
    /** The download manager's engine calls (the Downloads screens run them off the UI thread). */
    val downloads by lazy { DownloadHub(apps, alpine, cfg, { File(host(it)) }, ::removedByUser, ::say) }
    private val routes = MediaRoutes(this)
    private val requests = JsonFile.of(File(paths.root, "requests.json"))
    private val subtitles = JsonFile.of(File(paths.root, "subtitles.json"))
    private var ticker: ScheduledExecutorService? = null
    private val scrobbler = Scrobbler(ctx)
    private val work = Executors.newSingleThreadExecutor()
    private val notices = MediaNotices(ctx, cfg)
    private val guard = DownloadGuard(ctx, cfg, paths, ::host, { organizer.log.add(it) }, notices::lowSpace)
    @Volatile internal var snapshot: List<Torrent> = emptyList()
        private set
    @Volatile internal var clientStates: JSONArray = JSONArray()
        private set
    @Volatile private var lastAuto = 0L
    @Volatile private var organizePending = false
    /** qBittorrent torrents whose pieces were all checked again after finishing ("client:key"); only these are filed. */
    private val verifiedFile = JsonFile.of(File(paths.root, "verified.json"))
    private val verified: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet<String>().apply {
        verifiedFile.peek().optJSONArray(JsonFile.ITEMS)?.let { a -> for (i in 0 until a.length()) add(a.optString(i)) }
    }
    private val rechecking = HashMap<String, Long>()
    /** Torrents seen ready at the last tick, so "complete" is notified once; null until the first tick. */
    private var readySeen: Set<String>? = null
    private var lastReview = -1
    private var lastErrors = ""

    /** A text in the app's language: messages the engine gives to screens and notifications. */
    internal fun tr(id: Int, vararg args: Any): String = AppLocale.wrap(ctx, cfg.language).getString(id, *args)

    /** An error in the app's language where it has a text for it. */
    internal fun say(e: Throwable): String = if (e is Told) tr(e.text, *e.args) else e.message ?: e.javaClass.simpleName

    /** Why downloads wait ("wifi", "battery", "heat"), or null. */
    val holdReason: String? get() = guard.reason

    private val trackersFile = File(paths.root, "trackers.txt")
    @Volatile private var trackersFetching = false

    /** Loads the cached tracker list and, weekly, fetches a fresh one (only with [Config.trackersAuto]). */
    private fun refreshTrackers() {
        if (!cfg.trackersAuto) { TrackersCore.fetched = emptyList(); return }
        if (TrackersCore.fetched.isEmpty() && trackersFile.isFile) TrackersCore.fetched = TrackersCore.parse(runCatching { trackersFile.readText() }.getOrDefault(""))
        if (trackersFetching || (trackersFile.isFile && System.currentTimeMillis() - trackersFile.lastModified() < 7L * 86_400_000)) return
        trackersFetching = true
        work.execute {
            try {
                val list = TrackersCore.parse(String(Stremio.get(TrackersCore.LIST_URL, 15_000, 256 shl 10), Charsets.UTF_8))
                if (list.size >= 5) { trackersFile.writeText(list.joinToString("\n")); TrackersCore.fetched = list; organizer.log.add("Tracker list updated (${list.size})") }
                else trackersFile.setLastModified(System.currentTimeMillis())
            } catch (e: Exception) {
                organizer.log.add("Tracker list not updated: ${e.message}")
                // Try again in a day, not every tick.
                runCatching { if (!trackersFile.isFile) trackersFile.writeText(""); trackersFile.setLastModified(System.currentTimeMillis() - 6L * 86_400_000) }
            } finally { trackersFetching = false }
        }
    }

    fun start() {
        if (ticker != null) return
        scrobbler.start()
        stremio.tmdbKey = { cfg.tmdbKey }
        ticker = Executors.newSingleThreadScheduledExecutor().also {
            it.scheduleWithFixedDelay({ runCatching { tick() }.onFailure { e -> organizer.log.add("Tick failed: ${e.message}") } }, 5, 10, TimeUnit.SECONDS)
        }
    }

    fun stop() {
        scrobbler.stop()
        ticker?.shutdownNow(); ticker = null
        work.shutdownNow(); filing.shutdownNow(); series.stop(); movies.stop()
    }

    /** The media folders: Downloads/Movies and Downloads/Shows while torrents run, Movies and Shows once filed (see [MediaDirs]). */
    fun mediaDirs(): MediaDirs = folders.dirs()

    internal fun host(guest: String): String = mediaDirs().hostPath(guest)

    // --- requests -------------------------------------------------------------------------

    /** The requests as saved. Shared: read them, never change them. */
    internal fun requestsSnapshot(): List<JSONObject> = requests.peek().objects(JsonFile.ITEMS)

    private fun updateRequests(block: (MutableList<JSONObject>) -> Unit) = requests.edit { root ->
        val list = root.objects(JsonFile.ITEMS).toMutableList()
        block(list)
        // Finished and removed requests are kept for a while, as history.
        val now = System.currentTimeMillis()
        val (open, past) = list.partition { it.optString("state") in OPEN_STATES }
        val keep = past.filter { now - it.optLong("updated") < 30L * 86_400_000 }.takeLast(300).map { it.optString("id") }.toSet() + open.map { it.optString("id") }
        root.put(JsonFile.ITEMS, JSONArray(list.filter { it.optString("id") in keep }))
    }

    private fun identity(req: JSONObject) = Identity(
        req.optString("type"), req.optString("name"), req.optInt("year", 0).takeIf { it > 0 }, req.optString("imdb").takeIf { OrganizerCore.IMDB.matches(it) },
        req.optInt("season", -1).takeIf { it >= 0 }, req.optInt("episode", -1).takeIf { it >= 0 }?.let { listOf(it) }.orEmpty(),
    )

    /** Finished and, for qBittorrent, checked again piece by piece. aria2 checks each piece's hash as it arrives. */
    private fun ready(t: Torrent) = t.complete && (t.client != "qbittorrent" || t.id in verified)

    /** Asks qBittorrent to recheck each newly finished torrent once; a torrent that fails the check downloads the missing pieces again. */
    private fun verify(all: List<Torrent>, clients: List<TorrentClient>, qbitListed: Boolean) {
        val now = System.currentTimeMillis()
        var changed = false
        for (t in all) {
            if (t.client != "qbittorrent") continue
            val k = t.id
            if (t.complete && k in verified) continue
            if (verified.remove(k)) changed = true
            val checking = t.checking
            val asked = rechecking[k]
            if (!t.complete) {
                if (asked != null && !checking && now - asked > 20_000) { rechecking.remove(k); organizer.log.add("Check found missing pieces in ${t.name}: downloading them again") }
                continue
            }
            if (asked == null) {
                val c = clients.firstOrNull { it.id == t.client } ?: continue
                if (runCatching { c.recheck(t) }.isSuccess) { rechecking[k] = now; organizer.log.add("Checking ${t.name}") }
                continue
            }
            if (!checking && now - asked > 20_000) { verified += k; rechecking.remove(k); changed = true; organizer.log.add("Checked ${t.name}: complete") }
        }
        // Forget torrents qBittorrent no longer has.
        if (qbitListed) {
            val keys = all.filter { it.client == "qbittorrent" }.map { it.id }.toSet()
            rechecking.keys.retainAll(keys)
            if (verified.retainAll(keys)) changed = true
        }
        if (changed) runCatching { verifiedFile.save(JSONObject().put(JsonFile.ITEMS, JSONArray(verified.toList()))) }
    }

    internal fun torrentFor(req: JSONObject, list: List<Torrent> = snapshot): Torrent? {
        val hash = req.optString("infoHash").lowercase()
        return list.firstOrNull { it.client == req.optString("client") && ((hash.isNotEmpty() && it.infoHash?.lowercase() == hash) || it.key == req.optString("key")) }
    }

    // --- the tick -------------------------------------------------------------------------

    private fun tick() {
        refreshTrackers()
        val clients = TorrentClients.all(apps, alpine)
        val states = JSONArray()
        val all = mutableListOf<Torrent>()
        val online = mutableSetOf<String>()
        for (c in clients) {
            val list = runCatching { c.list() }
            states.put(JSONObject().put("id", c.id).put("running", list.isSuccess))
            list.getOrNull()?.let { online += c.id; all += it }
        }
        snapshot = all; clientStates = states
        ServerWidget.refresh(ctx)
        val now = System.currentTimeMillis()
        verify(all, clients, "qbittorrent" in online)
        val readyNow = all.filter(::ready).map { it.id }.toSet()
        readySeen?.let { seen -> all.filter { it.id in readyNow && it.id !in seen }.forEach { notices.downloaded(it.name) } }
        readySeen = readyNow
        guard.run(all, clients, online, now)
        val newlyComplete = follow(all, clients, online, now)
        series.tick(now); movies.tick(now)
        housekeeping(now)
        if (newlyComplete && cfg.organizeAuto) organizePending = true
        if (!organizing && (organizePending || (cfg.organizeAuto && now - lastAuto > 10 * 60_000))) {
            organizePending = false; lastAuto = now; organizing = true
            // On a thread of its own: copying a season to a card takes minutes, and downloads must be watched meanwhile.
            filing.execute { try { organizeNow(false) } catch (e: Exception) { organizer.log.add("Organizing failed: ${e.message}") } finally { organizing = false } }
        }
    }

    private val filing = Executors.newSingleThreadExecutor()
    @Volatile private var organizing = false

    /** The phone is online again, or on another network: what failed without it is tried again now. */
    fun online() { Stremio.forgive(); series.wake(); movies.wake() }

    private var lastTrakt = 0L
    private var lastSubtitles = 0L
    private var lastManifests = System.currentTimeMillis() - 23 * SeriesCore.HOUR

    /** What is done now and then, on the engine's own background thread. */
    private fun housekeeping(now: Long) {
        fun every(last: Long, ms: Long, name: String, block: () -> Unit): Long {
            if (now - last < ms) return last
            work.execute { runCatching(block).onFailure { organizer.log.add("$name failed: ${it.message}") } }
            return now
        }
        if (cfg.traktAuto) lastTrakt = every(lastTrakt, 10 * 60_000L, "Trakt list") { traktTick() }
        lastSubtitles = every(lastSubtitles, 10 * 60_000L, "Subtitles") { subtitlesTick() }
        lastManifests = every(lastManifests, SeriesCore.DAY, "Addon refresh") { stremio.refreshManifests() }
    }

    /** Brings the requests up to date with the clients; true when one of them has just finished. */
    private fun follow(all: List<Torrent>, clients: List<TorrentClient>, online: Set<String>, now: Long): Boolean {
        if (requestsSnapshot().none { it.optString("state") in OPEN_STATES }) return false
        var newlyComplete = false
        val failed = mutableListOf<Pair<JSONObject, Torrent?>>()
        updateRequests { reqs ->
            for (req in reqs) {
                val state = req.optString("state")
                if (state != "downloading" && state != "downloaded") continue
                val t = torrentFor(req, all)
                fun fail(reason: String) { req.put("state", "failed").put("reason", reason).put("updated", now); failed += JSONObject(req.toString()) to t }
                if (state == "downloading") {
                    val answering = req.optString("client") in online
                    // Written now and then only: it changes every tick while a download moves.
                    val moved = t != null && (t.progress > req.optDouble("lastProgress", -1.0) + 0.0005 || t.downSpeed > 0 || t.stallExempt || guard.holds(t))
                    if ((!answering || moved) && now - req.optLong("progressAt") > 60_000) { req.put("progressAt", now); if (t != null) req.put("lastProgress", t.progress) }
                    val verdict = SeriesCore.verdict(now, req.optLong("added"), req.optLong("progressAt", req.optLong("added")), t != null, answering, cfg.seriesStallHours * SeriesCore.HOUR,
                        broken = t?.state == "error" && diskFine())
                    // One the user picked is theirs to give up on: only a torrent that is gone from its client ends it.
                    if (verdict == SeriesCore.Verdict.MISSING || (verdict != SeriesCore.Verdict.OK && req.optBoolean("auto"))) { fail(verdict.name.lowercase()); continue }
                }
                if (t == null) {
                    // Finished, then taken out of the client by hand before it was filed: its files are found like any others.
                    if (state == "downloaded" && !organizing && req.optString("client") in online && now - req.optLong("updated") > 30 * 60_000) req.put("state", "removed").put("updated", now)
                    continue
                }
                if (req.has("fileIdx") && !req.optBoolean("selected") && t.hasMetadata) {
                    val client = clients.firstOrNull { it.id == t.client }
                    if (client != null && !guard.holds(t) && runCatching { client.selectOnly(t, req.getInt("fileIdx")) }.getOrDefault(false)) req.put("selected", true)
                    continue // The current snapshot still describes the old selection.
                }
                if (req.optString("key").isEmpty()) req.put("key", t.key)
                if (state == "downloading" && ready(t)) {
                    if (t.files.none { it.selected && MediaNameCore.isVideo(it.path) }) fail("novideo")
                    else { req.put("state", "downloaded").put("updated", now); newlyComplete = true }
                }
            }
        }
        for ((req, t) in failed) giveUp(req, t, clients)
        return newlyComplete
    }

    /** The download folder is there and has room: a torrent in error is then the torrent's fault. */
    private fun diskFine() = mediaDirs().let { d -> listOf(d.downloadsShows, d.downloadsMovies).all { (it.isDirectory || it.mkdirs()) && guard.freeAt(it) > 1L shl 30 } }

    private fun tracker(type: String): Tracker = if (type == "series") series else movies

    /** A download that failed: its release is blocked, its remains go (unless the user picked it), and the next one is looked for if the title is monitored. */
    private fun giveUp(req: JSONObject, t: Torrent?, clients: List<TorrentClient>) {
        val reason = req.optString("reason")
        organizer.log.add("Download failed ($reason): ${req.optString("release")}")
        if (t != null && req.optBoolean("auto")) discard(t, clients.firstOrNull { it.id == t.client })
        val tracker = tracker(req.optString("type"))
        tracker.block(req, reason)
        if (!tracker.tracks(req.optString("imdb"))) notices.failed(req.optString("name"), tr(reasonText(reason)))
    }

    /** Takes a torrent out of its client with everything it downloaded. */
    private fun discard(t: Torrent, client: TorrentClient?) {
        runCatching { client?.remove(t, deleteFiles = true) }
        if (client is Aria2) t.files.forEach { f -> File(host(f.path)).let { it.delete(); File(it.path + ".aria2").delete() } }
    }

    /** Runs the organizer against the current downloads; files subtitles and updates requests afterwards. */
    fun organizeNow(dryRun: Boolean): Organizer.Result {
        val all = snapshot
        val clients = TorrentClients.all(apps, alpine).associateBy { it.id }
        val busy = HashSet<String>()
        val reqs = requestsSnapshot().filter { it.optString("state") in OPEN_STATES }
        val pending = reqs.filter { it.has("fileIdx") && !it.optBoolean("selected") && it.optString("state") == "downloading" }
            .mapNotNull { torrentFor(it, all)?.id }.toSet()
        for (t in all) {
            if (!ready(t) || t.id in pending) {
                t.files.forEach { busy += host(it.path) }
                if (!t.hasMetadata && t.name.isNotEmpty()) for (g in listOf(MediaFoldersCore.GUEST_DL_MOVIES, MediaFoldersCore.GUEST_DL_SHOWS, MediaFoldersCore.GUEST_DOWNLOADS)) busy += host("$g/${t.name}")
            } else t.files.filter { !it.selected }.forEach { busy += host(it.path) }
        }
        val tracked = HashMap<String, Organizer.Tracked>()
        for (req in reqs) {
            val t = torrentFor(req, all)
            if (t != null && (!ready(t) || t.id in pending)) continue
            // Files left over from a request that was filed only in part still belong to it.
            val files = t?.files?.filter { it.selected }?.map { host(it.path) } ?: req.optJSONArray("waiting")?.let { a -> (0 until a.length()).map(a::getString).filter { File(it).isFile } }.orEmpty()
            for (f in files) tracked[f] = Organizer.Tracked(identity(req), req.getString("id"), req.optBoolean("auto"))
        }
        val takenAway = HashSet<String>()
        // A failed client poll cannot establish that an untracked file is safe to move.
        val states = clientStates
        val completeSnapshot = clients.size == states.length() && (0 until states.length()).all { states.getJSONObject(it).optBoolean("running") } &&
            all.none { it.hasMetadata && it.files.isEmpty() }
        val result = organizer.run(dryRun, busy, tracked, allowUntracked = completeSnapshot) { file -> detach(file, all, clients, takenAway) }
        if (dryRun) return result
        if (result.imported.isNotEmpty()) library.changed()
        notices.filed(result.imported)
        val errs = result.errors.joinToString("\n")
        if (errs.isNotEmpty() && errs != lastErrors) notices.error(errs)
        lastErrors = errs
        val review = organizer.reviewCount()
        if (lastReview >= 0 && review > lastReview) notices.review(review)
        lastReview = review
        if (reqs.isNotEmpty()) settle(tracked, result, all, clients, takenAway)
        for (p in result.plans.filter { it.destination in result.imported }) p.identity?.let { wantSubtitles(mediaDirs().lib(p.destination!!), it) }
        return result
    }

    /** Moving a file a client is seeding would break the torrent: take the torrent away first, keeping its files. */
    private fun detach(file: File, all: List<Torrent>, clients: Map<String, TorrentClient>, takenAway: MutableSet<String>) {
        val t = all.firstOrNull { t -> t.files.any { host(it.path) == file.path } } ?: return
        if (t.id in takenAway) return
        clients.getValue(t.client).remove(t, deleteFiles = false)
        takenAway += t.id
    }

    /**
     * Brings each request in line with what the organizer did with its videos: all dealt with means done (and
     * the torrent and its remains may go), some waiting for the user means "partial" until they decide.
     */
    private fun settle(tracked: Map<String, Organizer.Tracked>, result: Organizer.Result, all: List<Torrent>, clients: Map<String, TorrentClient>, takenAway: Set<String>) {
        val now = System.currentTimeMillis()
        val inReview = organizer.waiting()
        val failed = mutableListOf<Pair<JSONObject, Torrent?>>()
        val after = mutableListOf<() -> Unit>()
        updateRequests { list ->
            for (req in list) {
                if (req.optString("state") !in OPEN_STATES) continue
                val videos = tracked.filter { it.value.requestId == req.getString("id") }.keys.filter { MediaNameCore.isVideo(it) }
                if (videos.isEmpty()) {
                    // What was left to place is gone: the user dealt with it outside Aurel.
                    if (req.optString("state") == "partial" && torrentFor(req, all) == null) req.drop("waiting").put("state", if (req.has("files")) "organized" else "removed").put("updated", now)
                    continue
                }
                val dests = videos.mapNotNull { result.bySource[it] }
                val left = videos.filter { it !in result.bySource && it !in result.skipped }
                val t = torrentFor(req, all)
                val filed = (0 until (req.optJSONArray("files")?.length() ?: 0)).map { req.getJSONArray("files").getString(it) }
                if (dests.isNotEmpty()) req.put("files", JSONArray((filed + dests).distinct()))
                if (left.isNotEmpty()) {
                    // Not placed and not in review: an error (no space) that the next run may get past.
                    if (left.any { it in inReview } || t == null || t.id in takenAway) req.put("state", "partial").put("updated", now).put("waiting", JSONArray(left))
                    continue
                }
                req.drop("waiting").put("updated", now)
                if (dests.isEmpty() && filed.isEmpty() && result.skipped.filterKeys { it in videos }.values.all { it == "sample" }) {
                    req.put("state", "failed").put("reason", "sample"); failed += JSONObject(req.toString()) to t
                    continue
                }
                req.put("state", "organized")
                if (dests.isEmpty()) result.skipped[videos.first()]?.let { req.put("reason", it) }
                if (t != null) { val done = JSONObject(req.toString()); after += { cleanUp(done, t, clients[t.client], t.id in takenAway, dests.isNotEmpty(), result.bySource.keys) } }
            }
        }
        after.forEach { it() }
        for ((req, t) in failed) giveUp(req, t, clients.values.toList())
    }

    /** What stays of a filed download: in move mode nothing (samples and copies the library did not need go too), in link mode it keeps seeding unless the user said otherwise. */
    private fun cleanUp(req: JSONObject, t: Torrent, client: TorrentClient?, takenAway: Boolean, filed: Boolean, sources: Set<String>) {
        if (cfg.organizeMethod == "move") {
            // Another request may want other files of the same torrent (one episode each, out of a season).
            if (requestsSnapshot().any { it.optString("id") != req.optString("id") && it.optString("state") in OPEN_STATES && torrentFor(it, listOf(t)) != null }) return
            if (!takenAway) { if (!filed && req.optBoolean("auto")) discard(t, client); return }
            val roots = mediaDirs().scanRoots().map { it.first.absoluteFile.normalize() }.toSet()
            for (f in t.files.map { File(host(it.path)) }) if (f.isFile && f.path !in sources && f.delete()) LibraryFiles.pruneParents(f, roots)
            return
        }
        if (!cfg.removeFinished || takenAway || client == null) return
        val delete = t.safeToDelete(t.files.filter { host(it.path) in sources }.map { it.path }.toSet())
        if (delete) discard(t, client) else runCatching { client.remove(t, deleteFiles = false) }
    }

    /** Files a review entry as the user identified it. */
    internal fun resolveReview(id: String, identity: Identity, replace: Boolean): String {
        val clients = TorrentClients.all(apps, alpine)
        val all = clients.flatMap { c -> runCatching { c.list() }.getOrDefault(emptyList()) }
        val r = organizer.resolve(id, identity, replace) { file -> detach(file, all, clients.associateBy { it.id }, HashSet()) }
        library.changed()
        dealtWith(r.source, r.destination)
        wantSubtitles(mediaDirs().lib(r.destination), identity)
        return r.destination
    }

    internal fun ignoreReview(id: String): Boolean = organizer.ignore(id)?.also { dealtWith(it, null) } != null

    /** A waiting file of a request was filed ([dest]) or ignored by the user: with the last one, the request is done. */
    private fun dealtWith(source: String, dest: String?) = updateRequests { list ->
        for (req in list) {
            val waiting = req.optJSONArray("waiting")?.let { a -> (0 until a.length()).map(a::getString) } ?: continue
            if (req.optString("state") != "partial" || source !in waiting) continue
            val left = waiting - source
            if (dest != null) req.put("files", req.array("files").put(dest))
            if (left.isEmpty()) req.drop("waiting").put("state", "organized") else req.put("waiting", JSONArray(left))
            req.put("updated", System.currentTimeMillis())
        }
    }

    // --- subtitles -----------------------------------------------------------------------------

    /** Subtitles often appear days after a release: a new file is asked for at once and then again a few times. */
    private fun wantSubtitles(video: File, id: Identity) {
        val imdb = id.imdb ?: return
        if (cfg.subtitleLangs.isBlank()) return
        val videoId = if (id.series) StremioCore.videoId(imdb, id.season, id.episodes.firstOrNull()) else imdb
        subtitles.edit { r ->
            val list = r.array(JsonFile.ITEMS)
            if (list.objects().none { it.optString("path") == video.path }) list.put(JSONObject().put("path", video.path).put("type", id.type).put("id", videoId).put("tries", 0).put("next", 0))
        }
        lastSubtitles = 0
    }

    private fun subtitlesTick() {
        val now = System.currentTimeMillis()
        val due = subtitles.peek().objects(JsonFile.ITEMS).filter { it.optLong("next") <= now }.take(10)
        for (s in due) {
            val file = File(s.optString("path")); var offline = false
            val missing = if (!file.isFile) emptySet() else runCatching { organizer.fetchSubtitles(file, s.optString("type"), s.optString("id")) }.getOrElse { offline = true; setOf("?") }
            subtitles.edit { r ->
                val keep = r.objects(JsonFile.ITEMS).mapNotNull { x ->
                    if (x.optString("path") != file.path) return@mapNotNull x
                    val tries = x.optInt("tries") + if (offline) 0 else 1
                    if (missing.isEmpty() || tries > SUBTITLE_WAITS.size) null else x.put("tries", tries).put("next", now + if (offline) SeriesCore.HOUR else SUBTITLE_WAITS[tries - 1])
                }
                r.put(JsonFile.ITEMS, JSONArray(keep))
            }
        }
    }

    /** Looks for subtitles now, for a movie, a show, a season or an episode. Returns how many videos still lack one. */
    internal fun findSubtitles(type: String, id: String, season: Int?, episode: Int?): Pair<Int, Int> {
        if (cfg.subtitleLangs.isBlank()) throw ApiError(409, tr(R.string.err_no_subtitle_langs))
        val item = library.find(type, id) ?: throw ApiError(404, tr(R.string.err_not_in_library))
        val videos = item.videos.filterKeys { k -> season == null || (k.substringBefore(':') == "$season" && (episode == null || k.substringAfter(':') == "$episode")) }
            .entries.distinctBy { it.value }.take(60)
        val lacking = videos.count { (k, f) -> organizer.fetchSubtitles(f, type, if (k.isEmpty()) id else "$id:$k").isNotEmpty() }
        return videos.size to lacking
    }

    // --- downloads from Discover -----------------------------------------------------------

    /** What the user's settings allow and want for [type] ("movie" or "series"). */
    internal fun rules(type: String, torrentOnly: Boolean = false) = SeriesCore.Rules(
        cfg.streamMaxResolution, (if (type == "series") cfg.episodeMaxSizeGb else cfg.streamMaxSizeGb).toDouble(), cfg.seriesCutoff, cfg.seriesMinSeeders,
        cfg.seriesUpgrade, torrentOnly, cfg.seriesPacks, cfg.seriesPackMinSeeders,
        StremioCore.Taste(StremioCore.Taste.parse(cfg.releaseBlocked), StremioCore.Taste.parse(cfg.releasePreferred), cfg.releaseCodec, cfg.releaseNoHdr, cfg.releaseOriginal),
    )

    internal fun pickClient(): TorrentClient? = TorrentClients.pick(apps, alpine, cfg.torrentClient)

    internal fun startDownload(body: JSONObject, stream: StremioCore.Stream, pack: Boolean): JSONObject {
        val client = pickClient() ?: throw ApiError(409, tr(R.string.err_no_client))
        if (!client.running()) throw ApiError(409, tr(R.string.err_client_off, if (client.id == "aria2") "aria2" else "qBittorrent"))
        val link = stream.magnet() ?: stream.url ?: throw ApiError(400, tr(R.string.err_nothing_to_download))
        if (stream.infoHash == null && client !is Aria2) throw ApiError(409, tr(R.string.err_direct_needs_aria2))
        val hash = stream.infoHash
        requestsSnapshot().firstOrNull { hash != null && it.optString("infoHash") == hash && it.optString("state") in OPEN_STATES && (pack || !it.has("fileIdx") || it.optInt("fileIdx") == stream.fileIdx) }
            ?.let { throw ApiError(409, tr(R.string.err_already_downloading, it.optString("release"))) }
        val type = body.optString("type")
        val episode = body.optInt("episode", -1).takeIf { it >= 0 && !pack && type == "series" }
        val fileIdx = if (type == "series" && !pack) stream.fileIdx else stream.fileIdx?.takeIf { type == "movie" }
        // Decided before it downloads: a movie goes to Downloads/Movies, an episode or a season to Downloads/Shows.
        val target = mediaDirs().let { if (type == "series") it.downloadsShows else it.downloadsMovies }
        // One episode picked from a season pack: the pack's size says nothing about it.
        val need = if (type == "series" && fileIdx != null) 0L else stream.sizeBytes ?: 0L
        val free = guard.freeAt(target)
        if (need > 0 && free < need + (512L shl 20))
            throw ApiError(507, tr(R.string.notice_no_space, target.path, DownloadsCore.sizeText(need), DownloadsCore.sizeText(free)))
        val key = client.add(link, hash, fileIdx, MediaFoldersCore.guestFor(if (type == "series") "series" else "movie"))
        val now = System.currentTimeMillis()
        val req = JSONObject().put("id", now.toString(36) + (hash?.take(6) ?: "")).put("type", type).put("imdb", body.optString("id").substringBefore(':'))
            .put("name", body.optString("name")).put("year", body.optInt("year", 0)).put("poster", body.optString("poster"))
            .put("season", body.optInt("season", -1).takeIf { type == "series" && it >= 0 } ?: JSONObject.NULL)
            .put("episode", episode ?: JSONObject.NULL)
            .put("pack", pack).put("infoHash", hash ?: JSONObject.NULL).put("client", client.id).put("key", key)
            .put("release", stream.release).put("quality", stream.quality.label).put("size", stream.sizeBytes ?: 0)
            .put("addon", stream.addon).put("state", "downloading").put("added", now).put("updated", now)
            .put("score", stream.quality.score).put("auto", body.optBoolean("auto")).put("progressAt", now)
        if (fileIdx != null) req.put("fileIdx", fileIdx)
        if (client is Aria2 || fileIdx == null) req.put("selected", true)
        updateRequests { it += req }
        organizer.log.add("Downloading ${stream.release} with ${client.id}")
        return req
    }

    /** Finds the best stream for a title (or its season pack) that the settings allow, and starts it. */
    internal fun quick(b: JSONObject): JSONObject {
        val pack = b.optBoolean("pack")
        val type = b.optString("type"); val id = b.optString("id")
        val videoId = if (type == "series") StremioCore.videoId(id, b.optInt("season", 1), if (pack) 1 else b.optInt("episode", 1)) else id
        val client = pickClient() ?: throw ApiError(409, tr(R.string.err_no_client))
        val found = stremio.streams(type, videoId)
        if (found.addons == 0) throw ApiError(404, tr(R.string.title_no_addons))
        if (found.streams.isEmpty() && found.failed.size == found.addons) throw ApiError(502, tr(R.string.err_addons_offline))
        // Asked for by hand: a pack needs no more seeders than anything else.
        val rules = rules(type, client !is Aria2).let { it.copy(packMinSeeders = it.minSeeders) }
        val best = SeriesCore.acceptable(found.streams, rules, emptySet(), packOnly = pack).firstOrNull { it.seeders != 0 }
            ?: throw ApiError(404, if (found.streams.isEmpty()) tr(R.string.title_no_streams) else if (pack) tr(R.string.err_no_pack) else tr(R.string.err_nothing_fits, found.streams.size))
        return startDownload(b, best, pack)
    }

    /** What a backup keeps of the monitored titles, by type. */
    fun backupMonitored(): JSONObject = JSONObject().put("series", series.backup()).put("movies", movies.backup())

    fun restoreMonitored(b: JSONObject): Int =
        (b.optJSONObject("series")?.let(series::restore) ?: 0) + (b.optJSONObject("movies")?.let(movies::restore) ?: 0)

    /** Whether an enabled addon gives streams. */
    fun hasSource(): Boolean = stremio.hasStreams()

    /** The free space where shows download to. */
    fun freeForDownloads(): Long = guard.freeAt(mediaDirs().downloadsShows)

    /** How many downloads are running and their total speed, from the last tick. */
    fun downloadSummary(): Pair<Int, Long> = snapshot.filter { !it.complete }.let { it.size to it.sumOf { t -> t.downSpeed } }

    /** The user took a download off the Downloads screen: it is not a failure, and the same release is not fetched again. */
    private fun removedByUser(client: String, key: String) = markRemoved { it.optString("client") == client && (it.optString("key") == key || it.optString("infoHash").equals(key, true)) }

    private fun markRemoved(which: (JSONObject) -> Boolean) {
        val hit = mutableListOf<JSONObject>()
        updateRequests { list -> for (req in list) if (req.optString("state") in OPEN_STATES && which(req)) { req.put("state", "removed").put("updated", System.currentTimeMillis()); hit += JSONObject(req.toString()) } }
        for (req in hit) if (req.optBoolean("auto")) tracker(req.optString("type")).block(req, "removed", retryNow = false)
    }

    /** Asks for a run of the organizer on the next tick, now; false when the server (and so the clock) is off. */
    internal fun organizeSoon(): Boolean {
        val t = ticker ?: return false
        organizePending = true
        t.execute { runCatching { tick() } }
        return true
    }

    // --- library ---------------------------------------------------------------------------------

    /** Deletes from the library, and stops monitoring what was deleted so it does not come back. */
    internal fun deleteFromLibrary(type: String, id: String, season: Int?, episode: Int?): Long {
        val item = library.find(type, id) ?: throw ApiError(404, tr(R.string.err_not_in_library))
        if (season == null) tracker(type).set(id, JSONObject().put("monitored", false)) else series.monitor(id, season, episode, false)
        val freed = library.delete(item, season, episode)
        organizer.log.add("Deleted ${item.name}${season?.let { s -> " " + (episode?.let { "S%02dE%02d".format(s, it) } ?: "season $s") }.orEmpty()} (${DownloadsCore.sizeText(freed)})")
        return freed
    }

    /** Tells the library which title a folder really is. */
    internal fun rematch(type: String, id: String, to: Identity): String {
        val item = library.find(type, id) ?: throw ApiError(404, tr(R.string.err_not_in_library))
        val dir = library.rename(item, to)
        organizer.renamed(item.folder, dir)
        organizer.log.add("Renamed ${item.folder.name} to ${dir.name}")
        return dir.name
    }

    // --- Trakt -------------------------------------------------------------------------------

    private val trakt get() = Trakt(cfg)

    /** Trending, Coming soon and Recommended as catalogs of a pseudo addon whose address is [TRAKT]. */
    internal fun traktCatalogs(): List<JSONObject> {
        val t = trakt
        if (!cfg.traktShelves || !t.hasClientId) return emptyList()
        return TraktCore.shelves.filter { !it.signedIn || t.connected }.flatMap { s ->
            listOf("movie", "series").map { JSONObject().put("addon", "Trakt").put("url", TRAKT).put("type", it).put("id", s.id).put("name", s.name) }
        }
    }

    /** One page of a catalog of an addon, or of a Trakt list. */
    internal fun browse(url: String, type: String, id: String, skip: Int, genre: String?): List<StremioCore.MetaPreview> {
        if (url != TRAKT) return stremio.browse(url, type, id, skip, genre)
        val path = TraktCore.shelfPath(id, type, skip) ?: throw IllegalArgumentException("No such Trakt list")
        return TraktCore.titles(JSONArray(trakt.get(path)), type)
    }

    /** What is added to the Trakt "Download" list is monitored from then on: a movie until it is found, a show's first season. */
    private fun traktTick() {
        val t = trakt
        val slug = cfg.traktListSlug
        if (!cfg.traktAuto || !t.connected || slug.isEmpty()) return
        val items = TraktCore.titles(JSONArray(t.get("/users/me/lists/$slug/items")), "movie")
        val handled = TraktCore.setFromJson(cfg.traktHandled).toMutableSet()
        for (it in items.filter { it.id !in handled }) runCatching {
            tracker(it.type).add(it.id, it.name, it.year, it.poster, SeriesCore.Monitor.FIRST.key)
            handled += it.id
            organizer.log.add("Trakt Download list: monitoring ${it.name}")
        }.onFailure { e -> organizer.log.add("Trakt Download list: ${it.name}: ${e.message}") }
        val live = items.map { it.id }.toSet()
        cfg.traktHandled = JSONArray(handled.filter { it in live }).toString()
    }

    class ApiError(val status: Int, message: String) : Exception(message)

    /** One call of the API (see [MediaRoutes]). */
    fun handle(r: Request, seg: List<String>): Response = routes.handle(r, seg)

    companion object {
        /** Requests that are not finished: running, waiting to be filed, or partly waiting for the user. */
        val OPEN_STATES = setOf("downloading", "downloaded", "partial")
        const val TRAKT = "trakt:"
        /** When to look again for subtitles that were not there. */
        private val SUBTITLE_WAITS = listOf(SeriesCore.HOUR, 6 * SeriesCore.HOUR, SeriesCore.DAY, 3 * SeriesCore.DAY, 7 * SeriesCore.DAY)

        fun reasonText(reason: String): Int = when (reason) {
            "stalled" -> R.string.series_reason_stalled; "error" -> R.string.series_reason_error; "missing" -> R.string.series_reason_missing; "novideo" -> R.string.reason_novideo
            "sample" -> R.string.reason_sample; "lower" -> R.string.reason_lower; "duplicate" -> R.string.reason_duplicate; else -> R.string.series_reason_removed
        }
    }
}
