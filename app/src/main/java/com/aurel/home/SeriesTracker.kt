package com.aurel.home

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Monitored series, the way Sonarr keeps them (state in series.json, rules in [SeriesCore]).
 *
 * Every 30 minutes a series' episode list is read again from the addons; an aired, monitored episode
 * that is not in the library becomes wanted. A wanted episode is searched every 15 minutes through the
 * stream addons until a release that fits the user's settings is found; it then goes to the torrent
 * client like any other download and the organizer files it. A download that stalls or vanishes is
 * blocklisted and the next release is tried. Everything runs on one background thread, and only while the
 * server runs (the engine's tick calls [tick]).
 */
class SeriesTracker(
    private val engine: MediaEngine,
    private val cfg: Config,
    private val stremio: Stremio,
    private val organizer: Organizer,
    paths: Paths,
) {
    private val file = File(paths.root, "series.json")
    private val lock = Any()
    private val worker = Executors.newSingleThreadExecutor()
    private val busy = AtomicBoolean(false)
    @Volatile private var lastPass = 0L
    @Volatile private var kick = false

    fun stop() { worker.shutdownNow() }

    // --- storage ----------------------------------------------------------------------------

    private fun load(): JSONObject = runCatching { JSONObject(file.readText()) }.getOrElse { JSONObject() }

    private fun save(root: JSONObject) {
        val tmp = File(file.path + ".tmp"); tmp.writeText(root.toString())
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    private fun <T> edit(block: (JSONObject) -> T): T = synchronized(lock) { val r = load(); val out = block(r); save(r); out }

    private fun JSONObject.arr(k: String): JSONArray = optJSONArray(k) ?: JSONArray().also { put(k, it) }
    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }
    private fun JSONObject.seriesList() = arr("series").objects()
    private fun JSONObject.find(id: String) = seriesList().firstOrNull { it.optString("id") == id }
    private fun JSONObject.episodes(): List<JSONObject> = arr("episodes").objects()

    private fun JSONObject.episode() = SeriesCore.Episode(optInt("s"), optInt("e"), optString("t"), optLong("r", 0).takeIf { it > 0 })
    private fun JSONObject.key() = SeriesCore.key(optInt("s"), optInt("e"))
    private fun JSONObject.drop(vararg keys: String): JSONObject { keys.forEach { remove(it) }; return this }

    private fun log(line: String) = organizer.log.add(line)

    // --- rules ------------------------------------------------------------------------------

    private fun override(s: JSONObject): SeriesCore.Override {
        val o = s.optJSONObject("override") ?: return SeriesCore.Override()
        return SeriesCore.Override(
            o.optInt("maxRes", -1).takeIf { it >= 0 }, o.optInt("cutoff", -1).takeIf { it >= 0 },
            if (o.has("upgrade")) o.optBoolean("upgrade") else null,
        )
    }

    private fun rules(s: JSONObject?, torrentOnly: Boolean = false): SeriesCore.Rules {
        val base = SeriesCore.Rules(cfg.streamMaxResolution, cfg.streamMaxSizeGb.toDouble(), cfg.seriesCutoff, cfg.seriesMinSeeders, cfg.seriesUpgrade, torrentOnly, cfg.seriesPacks, cfg.seriesPackMinSeeders)
        return (s?.let(::override) ?: SeriesCore.Override()).apply(base)
    }

    // --- what the library and the downloads hold ----------------------------------------------------

    /** The "s:e" keys of a show's episodes on disk, with the quality score recorded when Aurel filed them. */
    private fun haveMap(id: String, name: String, year: Int?): Map<String, Int?> {
        val folder = engine.showFolder(id, name, year) ?: return emptyMap()
        val top = engine.mediaDirs().shows
        val scores = organizer.qualities()
        val out = HashMap<String, Int?>()
        folder.walkTopDown().maxDepth(2).filter { it.isFile && MediaNameCore.isVideo(it.name) && !it.name.startsWith(".") }.forEach { f ->
            val p = MediaNameCore.parse(f.name, f.parentFile?.name, f.parentFile?.parentFile?.name)
            val season = p.season ?: Regex("""(?i)season\s*(\d+)""").find(f.parentFile?.name.orEmpty())?.groupValues?.get(1)?.toIntOrNull() ?: 1
            val rel = OrganizerCore.SHOWS + "/" + f.path.removePrefix(top.path).trimStart('/')
            val score = if (scores.has(rel)) scores.optInt(rel) else null
            p.episodes.forEach { e -> out.putIfAbsent(SeriesCore.key(season, e), score) }
        }
        return out
    }

    private fun haveMap(s: JSONObject) = haveMap(s.optString("id"), s.optString("name"), s.optInt("year", 0).takeIf { it > 0 })

    /** What running downloads cover: single episodes, whole seasons, the whole show. */
    private class Coverage(val keys: Set<String>, val seasons: Set<Int>, val all: Boolean) {
        fun covers(season: Int, episode: Int) = all || season in seasons || SeriesCore.key(season, episode) in keys
    }

    private fun coverage(id: String): Coverage {
        val keys = HashSet<String>(); val seasons = HashSet<Int>(); var all = false
        for (r in engine.requestsSnapshot()) {
            if (r.optString("imdb") != id || r.optString("type") != "series" || r.optString("state") !in setOf("downloading", "downloaded")) continue
            if (r.optBoolean("pack")) { if (r.isNull("season") || r.optInt("season", -1) < 0) all = true else seasons += r.optInt("season") }
            else if (!r.isNull("season") && !r.isNull("episode")) keys += SeriesCore.key(r.optInt("season"), r.optInt("episode"))
        }
        return Coverage(keys, seasons, all)
    }

    // --- the clock --------------------------------------------------------------------------------

    /** Called every engine tick (10 s): cheap unless something is due. */
    fun tick(now: Long = System.currentTimeMillis()) {
        if (!kick && now - lastPass < PASS_MS) return
        if (synchronized(lock) { load().arr("series").length() == 0 && load().arr("lists").length() == 0 }) return
        if (!busy.compareAndSet(false, true)) return
        worker.execute {
            try { pass(System.currentTimeMillis()) } catch (e: Throwable) { log("Series pass failed: ${e.message}") } finally { busy.set(false) }
        }
    }

    private fun pass(now: Long) {
        lastPass = now; kick = false
        val due = synchronized(lock) { load().seriesList().filter { it.optBoolean("monitored", true) && now - it.optLong("checkedAt") >= SeriesCore.CHECK_MS }.map { it.getString("id") } }
        for (id in due.take(6)) {
            runCatching { refresh(id, now) }.onFailure { e ->
                log("Could not read the episodes of $id: ${e.message}")
                // Try again in five minutes, not on the next pass.
                edit { r -> r.find(id)?.put("checkedAt", now - SeriesCore.CHECK_MS + 5 * 60_000L) }
            }
        }
        runCatching { syncLists(now) }.onFailure { e -> log("List sync failed: ${e.message}") }
        if (cfg.seriesAuto) search(now)
    }

    /** Reads the episode list again and confirms the aired ones that are missing: the 30-minute step. */
    private fun refresh(id: String, now: Long) {
        val meta = stremio.meta("series", id, fresh = true) ?: throw java.io.IOException("No addon knows this show")
        val fresh = SeriesCore.fillDates(meta.videos.map { SeriesCore.Episode(it.season, it.episode, it.title, SeriesCore.parseReleased(it.released)) }.distinctBy { it.key })
        if (synchronized(lock) { load().find(id) } == null) return
        val have = haveMap(id, meta.name, meta.year)
        val cov = coverage(id)
        edit { root ->
            val s = root.find(id) ?: return@edit
            val mode = SeriesCore.Monitor.of(s.optString("monitor"))
            val oldByKey = s.episodes().associateBy { it.key() }
            val first = oldByKey.isEmpty()
            val initial = if (first) SeriesCore.initialMonitored(mode, fresh, have.keys, now) else emptySet()
            val out = JSONArray()
            for (e in fresh) {
                val o = oldByKey[e.key] ?: JSONObject().put("m", if (first) e.key in initial else (SeriesCore.monitorsNew(mode) && e.season > 0))
                    .also { if (!first && it.optBoolean("m")) log("New episode: ${meta.name} S%02dE%02d".format(e.season, e.episode)) }
                o.put("s", e.season).put("e", e.episode).put("t", e.title).put("r", e.released ?: 0L)
                val wants = (o.optBoolean("m") || o.optBoolean("force")) && SeriesCore.aired(e, now) && e.key !in have && !cov.covers(e.season, e.episode)
                if (wants) {
                    if (o.optLong("since") == 0L) {
                        o.put("since", now).put("next", now).put("tries", 0)
                        if (!first) log("Wanted: ${meta.name} S%02dE%02d has aired".format(e.season, e.episode))
                    }
                } else if (e.key in have || !o.optBoolean("m")) o.drop("since", "last").put("tries", 0)
                out.put(o)
            }
            s.put("episodes", out).put("checkedAt", now)
            if (meta.name.isNotEmpty()) s.put("name", meta.name)
            meta.year?.let { s.put("year", it) }
            meta.poster?.let { s.put("poster", it) }
            meta.background?.let { s.put("background", it) }
        }
    }

    // --- searching ----------------------------------------------------------------------------------

    private class Job(val id: String, val name: String, val season: Int, val episode: Int?, val pack: Boolean, val haveScore: Int?, val fresh: Boolean, val next: Long)

    private fun search(now: Long) {
        val jobs = synchronized(lock) { load().seriesList().filter { it.optBoolean("monitored", true) } }.flatMap { jobsFor(it, now) }
            .sortedWith(compareByDescending<Job> { it.pack }.thenByDescending { it.fresh }.thenBy { it.next })
            .take(MAX_SEARCHES)
        if (jobs.isEmpty()) return
        val client = TorrentClients.pick(engine.apps, engine.alpine, cfg.torrentClient)
        val ready = client != null && client.running()
        for (job in jobs) {
            // A season pack grabbed a moment ago covers the episodes queued behind it.
            if (!job.pack && job.episode != null && coverage(job.id).covers(job.season, job.episode)) continue
            if (!ready) { note(job, "noclient", now, count = false); continue }
            runCatching { execute(job, client!!, now) }.onFailure { e -> log("Search for ${job.name} failed: ${e.message}"); note(job, "error", now) }
        }
    }

    private fun jobsFor(s: JSONObject, now: Long): List<Job> {
        val id = s.getString("id"); val name = s.optString("name")
        val eps = s.episodes()
        if (eps.isEmpty()) return emptyList()
        val have = haveMap(s)
        val cov = coverage(id)
        val rules = rules(s)
        val monitored = eps.filter { it.optBoolean("m") }.map { it.key() }.toSet()
        val covered = eps.filter { cov.covers(it.optInt("s"), it.optInt("e")) }.map { it.key() }.toSet()
        val episodes = eps.map { it.episode() }
        val due = eps.filter { e ->
            (e.optBoolean("m") || e.optBoolean("force")) && SeriesCore.aired(e.episode(), now) && e.key() !in have && e.key() !in covered &&
                e.optLong("since") > 0 && e.optLong("next") <= now
        }
        val jobs = mutableListOf<Job>()
        val packSeasons = if (due.isEmpty() || !rules.packs) emptyList() else SeriesCore.packSeasons(episodes, monitored, have.keys, covered, now)
        val packNext = s.optJSONObject("packNext")
        for (season in packSeasons) {
            if (due.none { it.optInt("s") == season }) continue
            if ((packNext?.optLong(season.toString()) ?: 0L) > now) continue
            jobs += Job(id, name, season, null, true, null, true, 0)
        }
        for (e in due) {
            val ep = e.episode()
            jobs += Job(id, name, ep.season, ep.episode, false, null, ep.released?.let { now - it < 7 * SeriesCore.DAY } == true, e.optLong("next"))
        }
        if (rules.upgrade) for (e in eps) {
            val k = e.key()
            if (k !in have || k in covered || !e.optBoolean("m") || e.optLong("up") > now || !SeriesCore.upgradeWindow(e.episode(), now)) continue
            val score = have[k]
            if (SeriesCore.needsUpgrade(score, rules)) jobs += Job(id, name, e.optInt("s"), e.optInt("e"), false, score, false, e.optLong("up"))
        }
        return jobs
    }

    private fun execute(job: Job, client: TorrentClient, now: Long) {
        val s = synchronized(lock) { load().find(job.id) } ?: return
        val found = stremio.streams("series", StremioCore.videoId(job.id, job.season, job.episode ?: 1))
        if (found.addons == 0) { note(job, "noaddon", now, count = false); return }
        val rules = rules(s, torrentOnly = client !is Aria2)
        val list = SeriesCore.acceptable(found.streams, rules, blockedHashes(job.id), job.haveScore, job.pack)
        val best = list.firstOrNull { it.seeders != 0 }
        if (best == null) { note(job, if (found.streams.isEmpty()) "none" else "unsuitable", now); return }
        val body = JSONObject().put("type", "series").put("id", job.id).put("name", s.optString("name")).put("year", s.optInt("year", 0))
            .put("poster", s.optString("poster")).put("season", job.season).put("pack", job.pack).put("auto", true)
        job.episode?.let { body.put("episode", it) }
        try {
            engine.startDownload(body, best, job.pack)
            log("${if (job.haveScore != null) "Upgrading" else "Grabbed"} ${s.optString("name")} ${label(job)}: ${best.release}")
            note(job, "grabbed", now, count = false)
        } catch (e: MediaEngine.ApiError) {
            // "Already downloading" and "client not running" are not the release's fault.
            note(job, if (e.status == 409) "busy" else "error", now, count = e.status != 409)
        }
    }

    private fun label(job: Job) = if (job.pack) "season ${job.season}" else "S%02dE%02d".format(job.season, job.episode ?: 0)

    /** Records an attempt: when to look again, and why nothing was grabbed. */
    private fun note(job: Job, last: String, now: Long, count: Boolean = true) = edit { root ->
        val s = root.find(job.id) ?: return@edit
        if (job.pack) {
            val m = s.optJSONObject("packNext") ?: JSONObject().also { s.put("packNext", it) }
            m.put(job.season.toString(), now + if (last == "grabbed") SeriesCore.HOUR else SeriesCore.PACK_RETRY_MS)
            return@edit
        }
        val e = s.episodes().firstOrNull { it.optInt("s") == job.season && it.optInt("e") == job.episode } ?: return@edit
        e.put("last", last).put("lastAt", now)
        if (job.haveScore != null) { e.put("up", now + SeriesCore.UPGRADE_MS); return@edit }
        if (count) e.put("tries", e.optInt("tries") + 1)
        val delay = if (last == "grabbed") SeriesCore.SEARCH_MS else SeriesCore.searchDelay(now, e.optLong("r").takeIf { it > 0 }, e.optLong("since").takeIf { it > 0 } ?: now)
        e.put("next", now + delay)
        if (last == "grabbed") e.drop("force")
    }

    // --- blocklist ---------------------------------------------------------------------------------

    private fun blockedHashes(id: String): Set<String> = synchronized(lock) {
        val cutoff = System.currentTimeMillis() - SeriesCore.BLOCK_MS
        load().arr("blocklist").objects().filter { it.optString("id") == id && it.optLong("at") > cutoff }.map { it.optString("hash").lowercase() }.toSet()
    }

    /** A request of ours failed or was removed: its release is never taken again for that show, and the episode is searched at once. */
    fun block(req: JSONObject, reason: String, retryNow: Boolean = true) {
        val id = req.optString("imdb"); val hash = req.optString("infoHash").takeIf { it.isNotEmpty() && it != "null" }
        val now = System.currentTimeMillis()
        edit { root ->
            if (hash != null) {
                val list = root.arr("blocklist")
                if (list.objects().none { it.optString("hash").equals(hash, true) && it.optString("id") == id })
                    list.put(JSONObject().put("hash", hash.lowercase()).put("id", id).put("name", req.optString("name")).put("season", req.opt("season") ?: JSONObject.NULL)
                        .put("episode", req.opt("episode") ?: JSONObject.NULL).put("release", req.optString("release")).put("reason", reason).put("at", now))
                val keep = (0 until list.length()).map { list.getJSONObject(it) }.filter { now - it.optLong("at") < SeriesCore.BLOCK_MS }.takeLast(500)
                root.put("blocklist", JSONArray(keep))
            }
            val s = root.find(id) ?: return@edit
            if (req.optBoolean("pack")) s.optJSONObject("packNext")?.remove(req.optInt("season", -1).toString())
            val pack = req.optBoolean("pack"); val season = req.optInt("season", -1); val episode = req.optInt("episode", -1)
            for (e in s.episodes()) {
                val hit = if (pack) (req.isNull("season") || e.optInt("s") == season) else (e.optInt("s") == season && e.optInt("e") == episode)
                if (hit && retryNow) e.put("next", 0).drop("last")
            }
        }
        if (retryNow) kick = true
    }

    // --- import lists ------------------------------------------------------------------------------

    private fun syncLists(now: Long) {
        val lists = synchronized(lock) { load().arr("lists").objects().filter { now - it.optLong("syncedAt") >= LIST_MS } }
        for (l in lists) {
            val monitor = SeriesCore.Monitor.of(l.optString("monitor"))
            var added = 0
            runCatching {
                val items = stremio.browse(l.getString("url"), "series", l.getString("catalog"), 0, null).filter { it.id.startsWith("tt") }.take(l.optInt("limit", 25))
                val known = synchronized(lock) { load().seriesList().map { it.optString("id") }.toSet() }
                for (m in items.filter { it.id !in known }) if (runCatching { add(m.id, m.name, m.year, m.poster, monitor, silent = true) }.isSuccess) added++
            }.onFailure { e -> log("List ${l.optString("name")} failed: ${e.message}") }
            edit { r -> r.arr("lists").objects().firstOrNull { it.optString("url") == l.optString("url") && it.optString("catalog") == l.optString("catalog") }?.put("syncedAt", now) }
            if (added > 0) log("List ${l.optString("name")}: added $added shows")
        }
    }

    // --- adding, changing -------------------------------------------------------------------------

    /** Starts monitoring [id]: its episodes are read at once, and [mode] decides which ones are wanted. */
    fun add(id: String, name: String, year: Int?, poster: String?, mode: SeriesCore.Monitor, silent: Boolean = false) {
        require(OrganizerCore.IMDB.matches(id)) { "Only titles with an IMDb id can be monitored" }
        val now = System.currentTimeMillis()
        val meta = stremio.meta("series", id, fresh = true) ?: throw IllegalArgumentException("No addon knows this show")
        edit { root ->
            if (root.find(id) != null) return@edit
            root.arr("series").put(JSONObject().put("id", id).put("name", meta.name.ifEmpty { name }).put("year", meta.year ?: year ?: 0)
                .put("poster", meta.poster ?: poster ?: "").put("background", meta.background ?: "").put("monitor", mode.key)
                .put("monitored", mode != SeriesCore.Monitor.NONE).put("added", now).put("checkedAt", 0).put("episodes", JSONArray()))
        }
        refresh(id, now)
        if (!silent) log("Monitoring ${meta.name.ifEmpty { name }} (${mode.key})")
        kick = true
    }

    fun remove(id: String) = edit { root ->
        val list = root.arr("series"); val keep = list.objects().filter { it.optString("id") != id }
        root.put("series", JSONArray(keep)); keep.size != list.length()
    }

    fun set(id: String, b: JSONObject): Boolean = edit { root ->
        val s = root.find(id) ?: return@edit false
        if (b.has("monitored")) s.put("monitored", b.getBoolean("monitored"))
        if (b.has("monitor")) s.put("monitor", SeriesCore.Monitor.of(b.getString("monitor")).key)
        val o = s.optJSONObject("override") ?: JSONObject().also { s.put("override", it) }
        if (b.has("maxResolution")) if (b.getInt("maxResolution") < 0) o.remove("maxRes") else o.put("maxRes", b.getInt("maxResolution"))
        if (b.has("cutoff")) if (b.getInt("cutoff") < 0) o.remove("cutoff") else o.put("cutoff", b.getInt("cutoff"))
        if (b.has("upgrade")) when (b.getInt("upgrade")) { 1 -> o.put("upgrade", true); 0 -> o.put("upgrade", false); else -> o.remove("upgrade") }
        if (b.optBoolean("monitored")) s.put("checkedAt", 0)
        kick = true; true
    }

    /** Monitors or stops monitoring one episode, one season, or all of them. */
    fun monitor(id: String, season: Int?, episode: Int?, on: Boolean): Boolean = edit { root ->
        val s = root.find(id) ?: return@edit false
        val now = System.currentTimeMillis()
        for (e in s.episodes()) {
            if (season != null && e.optInt("s") != season) continue
            if (episode != null && e.optInt("e") != episode) continue
            if (season == null && e.optInt("s") == 0) continue
            e.put("m", on)
            if (!on) e.drop("since", "last", "force")
            else if (SeriesCore.aired(e.episode(), now) && e.optLong("since") == 0L) e.put("since", now).put("next", now).put("tries", 0)
        }
        if (on) s.put("monitored", true)
        s.put("checkedAt", 0); kick = true; true
    }

    /** Searches now: every wanted episode of the selection, even one that is not monitored. Returns how many are queued. */
    fun searchNow(id: String, season: Int?, episode: Int?): Int = edit { root ->
        val s = root.find(id) ?: return@edit 0
        val now = System.currentTimeMillis()
        val have = haveMap(s); val cov = coverage(id); var n = 0
        for (e in s.episodes()) {
            if (season != null && e.optInt("s") != season) continue
            if (episode != null && e.optInt("e") != episode) continue
            if (season == null && e.optInt("s") == 0) continue
            if (!SeriesCore.aired(e.episode(), now) || e.key() in have || cov.covers(e.optInt("s"), e.optInt("e"))) continue
            if (!e.optBoolean("m")) e.put("force", true)
            e.put("since", e.optLong("since").takeIf { it > 0 } ?: now).put("next", 0)
            s.optJSONObject("packNext")?.remove(e.optInt("s").toString())
            n++
        }
        if (n > 0) kick = true
        n
    }

    fun refreshAll() { edit { root -> root.seriesList().forEach { it.put("checkedAt", 0) } }; kick = true }

    // --- answers for the screens ---------------------------------------------------------------------

    private fun counts(s: JSONObject, have: Map<String, Int?>, cov: Coverage, now: Long): JSONObject {
        var total = 0; var haveN = 0; var missing = 0; var downloading = 0; var unaired = 0; var next = 0L
        for (e in s.episodes()) {
            if (e.optInt("s") == 0) continue
            val ep = e.episode(); val isHave = e.key() in have
            if (isHave) haveN++
            if (!e.optBoolean("m") && !isHave) continue
            total++
            when (SeriesCore.status(ep, e.optBoolean("m"), isHave, cov.covers(ep.season, ep.episode), false, now)) {
                SeriesCore.Status.WANTED -> missing++
                SeriesCore.Status.DOWNLOADING -> downloading++
                SeriesCore.Status.UNAIRED -> { unaired++; if (ep.released != null && (next == 0L || ep.released < next)) next = ep.released }
                else -> {}
            }
        }
        return JSONObject().put("total", total).put("have", haveN).put("missing", missing).put("downloading", downloading).put("unaired", unaired).put("next", next)
    }

    fun listJson(): JSONObject {
        val now = System.currentTimeMillis()
        val root = synchronized(lock) { load() }
        val out = JSONArray()
        for (s in root.seriesList()) {
            out.put(JSONObject().put("id", s.optString("id")).put("name", s.optString("name")).put("year", s.optInt("year", 0)).put("poster", s.optString("poster"))
                .put("monitored", s.optBoolean("monitored", true)).put("monitor", s.optString("monitor")).put("counts", counts(s, haveMap(s), coverage(s.optString("id")), now)))
        }
        return JSONObject().put("series", out).put("lists", root.arr("lists")).put("blocked", root.arr("blocklist").length())
    }

    fun itemJson(id: String): JSONObject {
        val now = System.currentTimeMillis()
        val s = synchronized(lock) { load().find(id) } ?: return JSONObject().put("tracked", false)
        val have = haveMap(s); val cov = coverage(id)
        val rules = rules(s)
        val eps = JSONArray()
        for (e in s.episodes().sortedWith(compareBy({ it.optInt("s") }, { it.optInt("e") }))) {
            val ep = e.episode(); val score = have[ep.key]
            val status = SeriesCore.status(ep, e.optBoolean("m"), ep.key in have, cov.covers(ep.season, ep.episode),
                ep.key in have && SeriesCore.needsUpgrade(score, rules) && SeriesCore.upgradeWindow(ep, now), now)
            eps.put(JSONObject().put("season", ep.season).put("episode", ep.episode).put("title", ep.title).put("released", ep.released ?: JSONObject.NULL)
                .put("monitored", e.optBoolean("m")).put("status", status.name.lowercase()).put("last", e.optString("last").ifEmpty { JSONObject.NULL })
                .put("next", e.optLong("next")).put("tries", e.optInt("tries")))
        }
        val o = s.optJSONObject("override") ?: JSONObject()
        return JSONObject().put("tracked", true).put("id", id).put("name", s.optString("name")).put("monitored", s.optBoolean("monitored", true)).put("monitor", s.optString("monitor"))
            .put("episodes", eps).put("counts", counts(s, have, cov, now))
            .put("override", JSONObject().put("maxResolution", o.optInt("maxRes", -1)).put("cutoff", o.optInt("cutoff", -1)).put("upgrade", if (o.has("upgrade")) (if (o.optBoolean("upgrade")) 1 else 0) else -1))
            .put("rules", JSONObject().put("maxResolution", rules.maxResolution).put("cutoff", rules.cutoff).put("upgrade", rules.upgrade))
    }

    /** Aired and upcoming episodes of every monitored series, for the calendar. */
    fun calendarJson(back: Int, ahead: Int): JSONObject {
        val now = System.currentTimeMillis()
        val entries = mutableListOf<SeriesCore.CalendarEntry>()
        val extra = HashMap<String, Pair<String, String>>()
        for (s in synchronized(lock) { load().seriesList() }) {
            if (!s.optBoolean("monitored", true)) continue
            val have = haveMap(s); val cov = coverage(s.optString("id"))
            for (e in s.episodes()) {
                val ep = e.episode(); val r = ep.released ?: continue
                if (ep.season == 0 || !e.optBoolean("m")) continue
                val st = SeriesCore.status(ep, true, ep.key in have, cov.covers(ep.season, ep.episode), false, now)
                entries += SeriesCore.CalendarEntry(s.optString("id"), s.optString("name"), ep.season, ep.episode, ep.title, r, st)
                extra[s.optString("id")] = s.optString("poster") to s.optString("name")
            }
        }
        val list = SeriesCore.calendar(entries, now, back, ahead)
        return JSONObject().put("now", now).put("entries", JSONArray(list.map { c ->
            JSONObject().put("id", c.series).put("name", c.name).put("season", c.season).put("episode", c.episode).put("title", c.title)
                .put("released", c.released).put("day", SeriesCore.day(c.released)).put("status", c.state.name.lowercase()).put("poster", extra[c.series]?.first.orEmpty())
        }))
    }

    /** Aired, monitored and missing, across all series: what is still being looked for. */
    fun wantedJson(): JSONObject {
        val now = System.currentTimeMillis()
        val out = JSONArray()
        for (s in synchronized(lock) { load().seriesList() }) {
            if (!s.optBoolean("monitored", true)) continue
            val have = haveMap(s); val cov = coverage(s.optString("id")); val rules = rules(s)
            for (e in s.episodes()) {
                val ep = e.episode()
                if (ep.season == 0) continue
                val wanted = SeriesCore.status(ep, e.optBoolean("m"), ep.key in have, cov.covers(ep.season, ep.episode), false, now) == SeriesCore.Status.WANTED
                val upgrade = ep.key in have && e.optBoolean("m") && SeriesCore.needsUpgrade(have[ep.key], rules) && SeriesCore.upgradeWindow(ep, now)
                if (!wanted && !upgrade) continue
                out.put(JSONObject().put("id", s.optString("id")).put("name", s.optString("name")).put("poster", s.optString("poster")).put("season", ep.season).put("episode", ep.episode)
                    .put("title", ep.title).put("released", ep.released ?: JSONObject.NULL).put("upgrade", upgrade).put("last", e.optString("last").ifEmpty { JSONObject.NULL })
                    .put("next", e.optLong("next")).put("tries", e.optInt("tries")))
            }
        }
        return JSONObject().put("wanted", out).put("auto", cfg.seriesAuto)
    }

    fun blocklistJson(): JSONObject = synchronized(lock) { JSONObject().put("blocklist", JSONArray(load().arr("blocklist").objects().asReversed())) }

    fun unblock(hash: String?, id: String?): Int = edit { root ->
        val list = root.arr("blocklist"); val keep = list.objects().filter { hash != null && !(it.optString("hash").equals(hash, true) && (id == null || it.optString("id") == id)) }
        root.put("blocklist", JSONArray(keep)); list.length() - keep.size
    }

    fun addList(url: String, type: String, catalog: String, name: String, mode: SeriesCore.Monitor, limit: Int) = edit { root ->
        val lists = root.arr("lists")
        if (lists.objects().none { it.optString("url") == url && it.optString("catalog") == catalog })
            lists.put(JSONObject().put("url", url).put("type", type).put("catalog", catalog).put("name", name).put("monitor", mode.key).put("limit", limit.coerceIn(5, 100)).put("syncedAt", 0))
        kick = true
    }

    fun removeList(url: String, catalog: String) = edit { root ->
        root.put("lists", JSONArray(root.arr("lists").objects().filter { !(it.optString("url") == url && it.optString("catalog") == catalog) }))
    }

    /** Shows already in the library that are not monitored yet, for the "import from library" list. */
    fun libraryCandidates(): JSONObject {
        val shows = engine.mediaDirs().shows
        val tracked = synchronized(lock) { load().seriesList().map { it.optString("id") }.toSet() }
        val out = JSONArray()
        shows.listFiles { f -> f.isDirectory && !f.name.startsWith(".") }.orEmpty().sortedBy { it.name }.forEach { d ->
            val (imdb, name, year) = OrganizerCore.readFolder(d.name)
            val meta = if (imdb != null) null else runCatching { stremio.identify(name, year, "series") }.getOrNull()
            val id = imdb ?: meta?.id ?: return@forEach
            if (id in tracked) return@forEach
            val n = d.walkTopDown().maxDepth(2).count { it.isFile && MediaNameCore.isVideo(it.name) }
            out.put(JSONObject().put("id", id).put("name", meta?.name ?: name).put("year", meta?.year ?: year ?: 0).put("poster", meta?.poster ?: LibraryIndex.poster(LibraryIndex.Item(id, "series", name, year, id, 0, emptyMap())) ?: "").put("files", n))
        }
        return JSONObject().put("shows", out)
    }

    /** Past downloads of series (kept 30 days): what was grabbed, what failed and why. */
    fun historyJson(): JSONObject {
        val items = engine.requestsSnapshot().filter { it.optString("type") == "series" }.sortedByDescending { it.optLong("updated") }.take(100)
        return JSONObject().put("history", JSONArray(items.map { r ->
            JSONObject().put("id", r.optString("id")).put("imdb", r.optString("imdb")).put("name", r.optString("name")).put("poster", r.optString("poster"))
                .put("season", r.opt("season") ?: JSONObject.NULL).put("episode", r.opt("episode") ?: JSONObject.NULL).put("pack", r.optBoolean("pack"))
                .put("release", r.optString("release")).put("quality", r.optString("quality")).put("state", r.optString("state"))
                .put("reason", r.optString("reason").ifEmpty { JSONObject.NULL }).put("auto", r.optBoolean("auto")).put("updated", r.optLong("updated"))
        }))
    }

    /** A string field, or null when it is missing, empty or JSON null. */
    private fun text(o: JSONObject, k: String) = o.optString(k).takeIf { it.isNotEmpty() && it != "null" }

    private fun intOrNull(b: JSONObject, k: String) = b.optInt(k, -1).takeIf { it >= 0 }

    fun route(r: Request, seg: List<String>): Response {
        val get = r.method == "GET"; val post = r.method == "POST"
        val id = if (get) r.query["id"].orEmpty() else ""
        return when {
            get && seg == listOf("list") -> Response.json(listJson())
            get && seg == listOf("item") -> Response.json(itemJson(id))
            post && seg == listOf("add") -> {
                val b = r.json(); val sid = b.optString("id")
                add(sid, b.optString("name"), b.optInt("year", 0).takeIf { it > 0 }, text(b, "poster"), SeriesCore.Monitor.of(b.optString("monitor")))
                Response.json(itemJson(sid))
            }
            post && seg == listOf("set") -> r.json().let { b -> if (set(b.optString("id"), b)) Response.json(itemJson(b.optString("id"))) else Response.error(404, "Not monitored") }
            post && seg == listOf("remove") -> if (remove(r.json().optString("id"))) Response.ok() else Response.error(404, "Not monitored")
            post && seg == listOf("monitor") -> r.json().let { b ->
                if (monitor(b.optString("id"), intOrNull(b, "season"), intOrNull(b, "episode"), b.optBoolean("on"))) Response.json(itemJson(b.optString("id"))) else Response.error(404, "Not monitored")
            }
            post && seg == listOf("search") -> r.json().let { b ->
                val ids = b.optString("id").ifEmpty { null }?.let { listOf(it) } ?: synchronized(lock) { load().seriesList().map { it.optString("id") } }
                Response.json(JSONObject().put("queued", ids.sumOf { searchNow(it, intOrNull(b, "season"), intOrNull(b, "episode")) }))
            }
            post && seg == listOf("refresh") -> { refreshAll(); Response.ok() }
            get && seg == listOf("calendar") -> Response.json(calendarJson(r.query["back"]?.toIntOrNull()?.coerceIn(0, 60) ?: 7, r.query["ahead"]?.toIntOrNull()?.coerceIn(1, 120) ?: 30))
            get && seg == listOf("wanted") -> Response.json(wantedJson())
            get && seg == listOf("history") -> Response.json(historyJson().put("blocklist", blocklistJson().getJSONArray("blocklist")))
            post && seg == listOf("blocklist", "remove") -> r.json().let { b -> Response.json(JSONObject().put("removed", unblock(b.optString("hash").ifEmpty { null }, b.optString("id").ifEmpty { null }))) }
            get && seg == listOf("import", "library") -> Response.json(libraryCandidates())
            post && seg == listOf("import") -> {
                val b = r.json(); val mode = SeriesCore.Monitor.of(b.optString("monitor"))
                val items = b.optJSONArray("items")?.objects().orEmpty().filter { OrganizerCore.IMDB.matches(it.optString("id")) }
                // Each show reads its episode list: that is slow for a long list, so it goes on in the background.
                worker.execute { for (m in items) runCatching { add(m.optString("id"), m.optString("name"), m.optInt("year", 0).takeIf { it > 0 }, text(m, "poster"), mode, silent = true) }
                    .onFailure { e -> log("Could not add ${m.optString("name")}: ${e.message}") }
                    log("Imported ${items.size} shows") }
                Response.json(JSONObject().put("queued", items.size))
            }
            post && seg == listOf("lists", "add") -> r.json().let { b ->
                addList(b.optString("url"), "series", b.optString("catalog"), b.optString("name"), SeriesCore.Monitor.of(b.optString("monitor")), b.optInt("limit", 25))
                Response.json(listJson())
            }
            post && seg == listOf("lists", "remove") -> r.json().let { b -> removeList(b.optString("url"), b.optString("catalog")); Response.json(listJson()) }
            else -> Response.error(404, "no such endpoint")
        }
    }

    companion object {
        /** The most a pass searches: each search asks every stream addon. */
        const val MAX_SEARCHES = 3
        /** The shortest time between passes. */
        const val PASS_MS = 60_000L
        const val LIST_MS = 12 * SeriesCore.HOUR
    }
}
