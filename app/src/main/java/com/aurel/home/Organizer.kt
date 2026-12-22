package com.aurel.home

import android.system.Os
import com.aurel.home.OrganizerCore.Action
import com.aurel.home.OrganizerCore.Identity
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * Files finished downloads into the library ([OrganizerCore] decides where), with a journal so a run
 * can be undone, a review list for what it can't place, and the subtitles that came with each video.
 * State lives in organizer.json. One run at a time: every public method holds the lock.
 */
class Organizer(
    private val paths: Paths,
    private val cfg: Config,
    private val stremio: Stremio,
    private val mediaDirs: () -> MediaDirs,
) {
    private val store = JsonFile.of(File(paths.root, "organizer.json"))
    val log = LogRing(300)
    @Volatile var running = false; private set

    /** A file that belongs to a Discover request, with what was asked for. */
    data class Tracked(val identity: Identity, val requestId: String, val auto: Boolean = false)

    /**
     * [bySource] also includes tracked videos from a partially completed import that are still in the library;
     * [skipped] are the tracked videos that will not be filed: "sample", "duplicate", "lower" or "ignored".
     */
    data class Result(val run: JSONObject?, val plans: List<OrganizerCore.Plan>, val imported: List<String>, val bySource: Map<String, String> = emptyMap(),
                      val skipped: Map<String, String> = emptyMap(), val errors: List<String> = emptyList())

    fun reviewCount(): Int = store.peek().objects("review").size
    /** The files waiting for the user's decision. */
    fun waiting(): Set<String> = store.peek().objects("review").map { it.optString("path") }.toSet()

    // --- state --------------------------------------------------------------------------

    fun stateJson(): JSONObject {
        val s = store.peek()
        return JSONObject().put("review", s.optJSONArray("review") ?: JSONArray())
            .put("runs", JSONArray(s.optJSONArray("runs")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.orEmpty().takeLast(15).reversed()
                .map { r -> JSONObject().put("id", r.optString("id")).put("at", r.optLong("at")).put("count", r.optJSONArray("items")?.length() ?: 0)
                    .put("undone", r.optBoolean("undone")).put("items", JSONArray((r.optJSONArray("items") ?: JSONArray()).let { a -> (0 until minOf(a.length(), 50)).map { i ->
                        val it = a.getJSONObject(i); JSONObject().put("source", it.optString("source")).put("dest", it.optString("dest")).put("action", it.optString("action")) } })) }))
            .put("running", running)
            .put("lastRun", s.optLong("lastRun"))
            .put("lastError", s.optString("lastError").ifEmpty { null } ?: JSONObject.NULL)
    }

    /** The library-relative path of a file in Movies or Shows; null for any other file. */
    private fun relative(f: File): String? = mediaDirs().let { d ->
        listOf(OrganizerCore.MOVIES to d.movies, OrganizerCore.SHOWS to d.shows).firstNotNullOfOrNull { (top, dir) -> f.path.takeIf { it.startsWith(dir.path + "/") }?.let { top + it.removePrefix(dir.path) } }
    }

    /** The quality score recorded when Aurel filed [f]; null for a file it did not file. */
    fun quality(f: File): Int? = store.peek().optJSONObject("quality")?.let { q -> relative(f)?.takeIf(q::has)?.let(q::optInt) }

    /** A title's folder got a new name: its files keep their quality scores. */
    fun renamed(from: File, to: File) = synchronized(lock) {
        store.edit { s ->
            val old = relative(from) ?: return@edit; val new = relative(to) ?: return@edit
            for (part in listOf("quality", "done")) s.optJSONObject(part)?.let { o ->
                for (k in o.keys().asSequence().toList()) {
                    if (part == "quality" && k.startsWith("$old/")) o.put(new + k.removePrefix(old), o.remove(k))
                    else if (part == "done" && o.optString(k).startsWith("$old/")) o.put(k, new + o.optString(k).removePrefix(old))
                }
            }
        }
    }

    private fun JSONObject.child(k: String): JSONObject = optJSONObject(k) ?: JSONObject().also { put(k, it) }

    fun libraryCounts(): JSONObject {
        val d = mediaDirs()
        fun count(dir: File) = dir.listFiles { f -> f.isDirectory && !f.name.startsWith(".") }?.size ?: 0
        return JSONObject().put("movies", count(d.movies)).put("shows", count(d.shows))
            .put("free", d.movies.usableSpace).put("root", d.base.path)
    }

    // --- the library as the planner sees it -----------------------------------------------

    private inner class DiskLibrary(private val d: MediaDirs, private val quality: JSONObject) : OrganizerCore.Library {
        override fun size(path: String) = d.lib(path).takeIf { it.isFile }?.length()
        override fun folders(top: String) = d.libTop(top).let { dir -> dir.list()?.filter { !it.startsWith(".") && File(dir, it).isDirectory }.orEmpty() }
        override fun video(folder: String, base: String): String? =
            d.lib(folder).list()?.firstOrNull { MediaNameCore.isVideo(it) && it.substringBeforeLast('.') == base }?.let { "$folder/$it" }
        override fun quality(path: String) = if (quality.has(path)) quality.optInt(path) else null
    }

    // --- running ------------------------------------------------------------------------

    /**
     * Plans every finished video in Downloads and, unless [dryRun], files what can be filed.
     * [busy] are host paths still downloading; [tracked] maps host paths to their requests;
     * [beforeMove] runs before a file is moved (to take it away from its torrent client).
     */
    fun run(dryRun: Boolean, busy: Set<String>, tracked: Map<String, Tracked>, allowUntracked: Boolean, beforeMove: (File) -> Unit = {}): Result = synchronized(lock) {
        running = !dryRun
        try { runLocked(dryRun, busy, tracked, allowUntracked, beforeMove) } finally { running = false }
    }

    private fun runLocked(dryRun: Boolean, busy: Set<String>, tracked: Map<String, Tracked>, allowUntracked: Boolean, beforeMove: (File) -> Unit): Result {
        val dirs = mediaDirs()
        val state = store.copy()
        val done = state.child("done")
        val qualities = state.child("quality")
        val lookups = state.child("lookups")
        val lib = DiskLibrary(dirs, qualities)
        val now = System.currentTimeMillis()

        // Each download folder on its own: paths are relative to it, so a torrent's top folder stays its root.
        data class Found(val file: File, val rel: String, val hint: String?, val subs: Map<String, File>, val videosInRoot: Int)
        val found = mutableListOf<Found>()
        val roots = dirs.scanRoots()
        val kindDirs = roots.filter { it.second != null }.map { it.first.absoluteFile.normalize() }.toSet()
        for ((dir, hint) in roots) {
            val videos = mutableListOf<File>(); val subs = mutableListOf<File>()
            walk(dir, videos, subs, skip = if (hint == null) kindDirs else emptySet())
            fun rel(f: File) = f.path.removePrefix(dir.path).trimStart('/')
            val subsByRel = subs.associateBy(::rel)
            val perRoot = videos.groupingBy { rel(it).substringBefore('/', "") }.eachCount()
            for (v in videos) found += Found(v, rel(v), hint, subsByRel, perRoot[rel(v).substringBefore('/', "")] ?: 1)
        }

        val plans = mutableListOf<OrganizerCore.Plan>()
        val items = JSONArray()
        val review = JSONArray()
        val imported = mutableListOf<String>()
        val bySource = LinkedHashMap<String, String>()
        val skipped = LinkedHashMap<String, String>()
        val errors = mutableListOf<String>()
        val runId = now.toString(36)
        val stillThere = HashSet<String>()

        for (fd in found) {
            val f = fd.file; val r = fd.rel
            val key = "${f.path}|${f.length()}"
            stillThere += f.path
            if (f.path in busy || busy.any { f.path.startsWith("$it/") }) continue
            if (done.has(key)) {
                val previous = done.optString(key)
                if (f.path in tracked) {
                    if ('/' !in previous) skipped[f.path] = previous
                    else if (dirs.lib(previous).let { it.isFile && it.length() == f.length() }) bySource[f.path] = previous
                }
                continue
            }
            val t = tracked[f.path]
            // Untracked files may still be written by something else: wait until they have been quiet for two minutes.
            if (t == null && (!allowUntracked || now - f.lastModified() < 120_000)) {
                if (!allowUntracked) state.optJSONArray("review")?.let { previous ->
                    for (i in 0 until previous.length()) {
                        val entry = previous.getJSONObject(i)
                        if (entry.optString("path") == f.path && entry.optLong("size") == f.length()) review.put(entry)
                    }
                }
                continue
            }
            var candidate = OrganizerCore.Candidate(r, f.length(), request = t?.identity, hint = fd.hint)
            if (t == null && cfg.organizeLookup) candidate = candidate.copy(lookup = lookup(candidate, lookups))
            val plan = OrganizerCore.plan(candidate, lib)
            plans += plan
            if (dryRun) continue
            // A release the user picked by hand is not dropped for being worse than the copy in the library: they decide.
            val action = if (plan.action == Action.LOWER && t != null && !t.auto) Action.REVIEW else plan.action
            when (action) {
                Action.IMPORT, Action.UPGRADE -> {
                    val item = runCatching { place(f, plan, dirs, runId, fd.subs, r, fd.videosInRoot, beforeMove) }
                        .getOrElse { e -> log.add("Could not file ${f.name}: ${e.message}"); errors += "${f.name}: ${e.message}"; null } ?: continue
                    items.put(item); imported += plan.destination!!; bySource[f.path] = plan.destination
                    qualities.put(plan.destination, plan.quality.score)
                    done.put(key, plan.destination)
                    log.add("${if (plan.action == Action.UPGRADE) "Upgraded" else "Added"} ${plan.destination}")
                }
                Action.DUPLICATE, Action.LOWER, Action.SAMPLE -> { done.put(key, action.name.lowercase()); if (t != null) skipped[f.path] = action.name.lowercase() }
                Action.EXISTS, Action.REVIEW -> review.put(reviewJson(f.path, f.length(), plan, fd.hint))
            }
        }
        if (!dryRun) {
            // Review entries for files that were dealt with or deleted go away.
            state.put("review", review)
            // Forget what is no longer in Downloads, so the state doesn't grow forever.
            done.keys().asSequence().toList().filter { k -> k.substringBeforeLast('|').let { it !in stillThere && !(it.startsWith("/") && File(it).exists()) } }.forEach { done.remove(it) }
            if (items.length() > 0) {
                val runs = state.array("runs")
                runs.put(JSONObject().put("id", runId).put("at", now).put("items", items))
                while (runs.length() > 30) runs.remove(0)
            }
            state.put("lastRun", now).remove("lastError")
            store.save(state)
            if (cfg.organizeMethod == "move") {
                val keep = roots.map { it.first.absoluteFile.normalize() }.toSet()
                for (path in bySource.keys) LibraryFiles.pruneParents(File(path), keep)
            }
            purgeTrash(dirs)
        }
        return Result(if (items.length() > 0) JSONObject().put("id", runId).put("count", items.length()) else null, plans, imported, bySource, skipped, errors)
    }

    private fun reviewJson(path: String, size: Long, plan: OrganizerCore.Plan, hint: String?) = JSONObject()
        .put("id", Integer.toHexString(path.hashCode())).put("path", path).put("hint", hint ?: JSONObject.NULL).put("size", size).put("reason", plan.reason)
        .put("action", plan.action.name.lowercase()).put("replaces", plan.replaces ?: JSONObject.NULL)
        .put("guess", plan.identity?.let { identityJson(it) } ?: JSONObject.NULL)

    fun identityJson(id: Identity): JSONObject = JSONObject().put("type", id.type).put("name", id.name).put("year", id.year ?: JSONObject.NULL)
        .put("imdb", id.imdb ?: JSONObject.NULL).put("season", id.season ?: JSONObject.NULL).put("episodes", JSONArray(id.episodes))

    /** An online match for an untracked file, remembered so each title is looked up once. */
    private fun lookup(c: OrganizerCore.Candidate, cache: JSONObject): Identity? {
        val parsed = MediaNameCore.parse(c.name, c.parentName, c.grandparentName)
        val guess = OrganizerCore.identify(c, parsed) ?: return null
        // Misses are remembered too: a new TMDB key gets its own entries, so earlier misses are tried again.
        val key = (if (cfg.tmdbKey.isNotBlank()) "tmdb:" else "") + guess.type + ":" + MediaNameCore.normalize(guess.name) + ":" + (guess.year ?: "")
        val hit = cache.optJSONObject(key)
        val meta = if (hit != null) hit.takeIf { it.has("id") } else {
            val m = runCatching { stremio.identify(guess.name, guess.year, guess.type) }.getOrNull()
            (m?.let { JSONObject().put("id", it.id).put("name", it.name).put("year", it.year ?: JSONObject.NULL) } ?: JSONObject()).also { cache.put(key, it) }
                .takeIf { it.has("id") }
        } ?: return null
        return guess.copy(name = meta.optString("name"), year = meta.optInt("year", 0).takeIf { it > 0 } ?: guess.year, imdb = meta.optString("id"))
    }

    /** Puts one file (and its subtitles) in the library; returns the journal entry. */
    private fun place(src: File, plan: OrganizerCore.Plan, dirs: MediaDirs, runId: String, subs: Map<String, File>, srcRel: String, videosInRoot: Int, beforeMove: (File) -> Unit): JSONObject {
        val dest = dirs.lib(plan.destination!!)
        dest.parentFile!!.mkdirs()
        val item = JSONObject().put("source", src.path).put("dest", dest.path).put("action", plan.action.name.lowercase())
        fun install(): String {
            if (dest.exists()) throw IOException("Already exists: $dest")
            return transfer(src, dest, cfg.organizeMethod, beforeMove)
        }
        val method = if (plan.action == Action.UPGRADE && plan.replaces != null && dirs.lib(plan.replaces).isFile) {
            val old = dirs.lib(plan.replaces)
            val trash = File(dirs.libTop(plan.replaces.substringBefore('/')), ".aurel-trash/$runId/${plan.replaces.substringAfter('/')}")
            item.put("trash", trash.path).put("replaced", old.path)
            LibraryFiles.replace(old, trash, ::install)
        } else install()
        item.put("size", dest.length()).put("modified", dest.lastModified())
        item.put("method", method)
        // Subtitles that came with it, named for the video.
        val base = dest.name.substringBeforeLast('.')
        val placed = JSONArray()
        val mine = OrganizerCore.subtitlesFor(srcRel, subs.keys.toList(), videosInRoot).mapNotNull { subs[it] }
        for (s in mine) runCatching {
            val info = OrganizerCore.subtitleInfo(s.name, src.name.substringBeforeLast('.'))
            val name = OrganizerCore.subtitleName(base, info, MediaNameCore.extension(s.name)) { File(dest.parentFile, it).exists() }
            val d = File(dest.parentFile, name)
            val how = transfer(s, d, if (cfg.organizeMethod == "move") "move" else "copy") {}
            placed.put(JSONObject().put("source", s.path).put("dest", d.path).put("method", how)
                .put("size", d.length()).put("modified", d.lastModified()))
        }
        item.put("subs", placed)
        return item
    }

    /** Hard link (seeding continues, no extra space), else copy; or move. Returns what was done. */
    private fun transfer(src: File, dest: File, method: String, beforeMove: (File) -> Unit): String {
        if (method == "link") {
            if (runCatching { Os.link(src.path, dest.path) }.isSuccess) return "link"
            LibraryFiles.copy(src, dest); return "copy"
        }
        if (method == "copy") { LibraryFiles.copy(src, dest); return "copy" }
        // To another drive it is a copy: check the space before the torrent is taken away, so a failed move loses nothing.
        val otherDrive = runCatching { Os.stat(src.path).st_dev != Os.stat(dest.parentFile!!.path).st_dev }.getOrDefault(false)
        if (otherDrive) {
            val free = dest.parentFile!!.usableSpace
            if (free < src.length() + (64L shl 20))
                throw java.io.IOException("not enough space in ${dest.parentFile!!.path}: needs ${DownloadsCore.sizeText(src.length())}, ${DownloadsCore.sizeText(free)} free")
        }
        beforeMove(src)
        val size = src.length()
        if (src.renameTo(dest)) {
            if (dest.length() != size) throw java.io.IOException("${dest.name} has the wrong size after moving")
            return "move"
        }
        // Another drive: copy, check, and only then delete the download.
        LibraryFiles.copy(src, dest)
        if (!src.delete()) log.add("Copied ${src.name} but could not delete the original")
        return "move"
    }

    private fun walk(dir: File, videos: MutableList<File>, subs: MutableList<File>, depth: Int = 0, skip: Set<File> = emptySet()) {
        if (depth > 6) return
        val list = dir.listFiles() ?: return
        val names = list.map { it.name }.toSet()
        for (f in list) {
            if (f.name.startsWith(".")) continue
            if (f.isDirectory) { if (f.absoluteFile.normalize() !in skip) walk(f, videos, subs, depth + 1, skip); continue }
            if (f.name.endsWith(".!qB") || f.name.endsWith(".part") || "${f.name}.aria2" in names) continue
            if (MediaNameCore.isVideo(f.name)) videos += f else if (MediaNameCore.isSubtitle(f.name)) subs += f
        }
    }

    private fun purgeTrash(d: MediaDirs) {
        val cutoff = System.currentTimeMillis() - 7L * 86_400_000
        for (root in listOf(d.movies, d.shows, d.base)) File(root, ".aurel-trash").listFiles()?.filter { (it.name.toLongOrNull(36) ?: 0) < cutoff }?.forEach { it.deleteRecursively() }
    }

    // --- undo, review ---------------------------------------------------------------------

    /** Reverses a run: links and copies are deleted, moves go back, replaced files come back. */
    fun undo(runId: String): Int = synchronized(lock) {
        val state = store.copy()
        val runs = state.array("runs")
        val run = (0 until runs.length()).map(runs::getJSONObject).firstOrNull { it.optString("id") == runId && !it.optBoolean("undone") }
            ?: throw IllegalArgumentException("Nothing to undo for that run")
        val items = run.getJSONArray("items")
        var n = 0
        fun reverse(entry: JSONObject) {
            if (entry.optBoolean("reversed")) return
            val dest = File(entry.getString("dest"))
            if (entry.has("size") && (dest.length() != entry.getLong("size") || dest.lastModified() != entry.getLong("modified")))
                throw IOException("The library file has changed: $dest")
            LibraryFiles.undoTransfer(File(entry.getString("source")), dest, entry.optString("method") == "move")
            entry.put("reversed", true)
        }
        try {
            for (i in items.length() - 1 downTo 0) {
                val item = items.getJSONObject(i)
                if (item.optBoolean("undone")) continue
                val dest = File(item.getString("dest"))
                val trash = if (item.has("trash")) File(item.getString("trash")) else null
                if (trash != null && !item.optBoolean("restored") && !trash.isFile) throw IOException("The previous file is no longer in the trash")
                reverse(item)
                if (trash != null && !item.optBoolean("restored")) {
                    val old = File(item.getString("replaced"))
                    if (old.exists() || !trash.renameTo(old)) throw IOException("Could not restore $old")
                    item.put("restored", true)
                }
                item.optJSONArray("subs")?.let { subs -> for (j in 0 until subs.length()) reverse(subs.getJSONObject(j)) }
                item.put("undone", true)
                val dirs = mediaDirs()
                LibraryFiles.pruneParents(dest, setOf(dirs.movies, dirs.shows).map { it.absoluteFile.normalize() }.toSet())
                n++
            }
        } catch (e: IOException) {
            store.save(state) // Retrying must not reverse a transfer twice.
            throw e
        }
        run.put("undone", true)
        val done = state.child("done")
        val dests = (0 until items.length()).map { items.getJSONObject(it).getString("dest") }.toSet()
        val d = mediaDirs()
        done.keys().asSequence().toList().filter { k -> done.optString(k).let { v -> v.contains('/') && d.lib(v).path in dests } }.forEach { done.remove(it) }
        store.save(state)
        log.add("Undid run $runId ($n files)")
        n
    }

    /** Files a review entry as the user identified it ([replace]: replace the copy in the library). */
    fun resolve(id: String, identity: Identity, replace: Boolean, beforeMove: (File) -> Unit): Resolved = synchronized(lock) {
        val state = store.copy()
        val review = state.array("review")
        val idx = (0 until review.length()).firstOrNull { review.getJSONObject(it).optString("id") == id } ?: throw IllegalArgumentException("That file is no longer waiting")
        val entry = review.getJSONObject(idx)
        val dirs = mediaDirs()
        val path = entry.getString("path")
        val f = if (path.startsWith("/")) File(path) else File(dirs.downloads, path)
        if (!f.isFile) { review.remove(idx); store.save(state); throw IllegalArgumentException("The file is gone") }
        val qualities = state.child("quality")
        // Relative to the folder above the file's own, so the planner still sees the torrent folder's name.
        val above = f.parentFile!!.parentFile ?: f.parentFile!!
        val rel = f.path.removePrefix(above.path).trimStart('/')
        val plan = OrganizerCore.planManual(OrganizerCore.Candidate(rel, f.length()), identity, DiskLibrary(dirs, qualities), replace)
        if (plan.action !in setOf(Action.IMPORT, Action.UPGRADE)) throw IllegalArgumentException(plan.reason)
        val runId = System.currentTimeMillis().toString(36)
        val subs = mutableListOf<File>(); walk(f.parentFile!!, mutableListOf(), subs)
        val size = f.length()
        val item = place(f, plan, dirs, runId, subs.associateBy { it.path.removePrefix(above.path).trimStart('/') }, rel, 1, beforeMove)
        val destination = requireNotNull(plan.destination)
        qualities.put(destination, plan.quality.score)
        state.child("done").put("${f.path}|$size", plan.destination)
        review.remove(idx)
        state.array("runs").put(JSONObject().put("id", runId).put("at", System.currentTimeMillis()).put("items", JSONArray().put(item)))
        store.save(state)
        log.add("Added ${plan.destination}")
        Resolved(f.path, destination)
    }

    /** A file from the review list that is now in the library: where it was, and its library-relative place. */
    data class Resolved(val source: String, val destination: String)

    /** Drops a review entry; returns the file's path, or null when it was no longer waiting. */
    fun ignore(id: String): String? = synchronized(lock) {
        val state = store.copy(); val review = state.array("review")
        val idx = (0 until review.length()).firstOrNull { review.getJSONObject(it).optString("id") == id } ?: return@synchronized null
        val e = review.getJSONObject(idx)
        state.child("done").put("${e.getString("path")}|${e.optLong("size")}", "ignored")
        review.remove(idx); store.save(state); e.getString("path")
    }

    // --- subtitles from addons ------------------------------------------------------------

    /**
     * Fetches the wanted languages that [dest] lacks, from subtitle addons; returns the ones still missing.
     * Throws when no addon could be reached.
     */
    fun fetchSubtitles(dest: File, type: String, videoId: String): Set<String> {
        val wanted = cfg.subtitleLangs.split(',', ' ').mapNotNull { OrganizerCore.languageCode(it) }.distinct()
        if (wanted.isEmpty() || !dest.isFile) return emptySet()
        val base = dest.name.substringBeforeLast('.')
        val have = dest.parentFile!!.list().orEmpty().filter { MediaNameCore.isSubtitle(it) && it.startsWith(base) }
            .mapNotNull { OrganizerCore.subtitleInfo(it, base).lang }.toSet()
        val missing = (wanted - have).toMutableSet()
        if (missing.isEmpty()) return missing
        val found = stremio.subtitles(type, videoId, mapOf("filename" to dest.name, "videoSize" to dest.length().toString()))
        for (lang in missing.toList()) for (sub in found.filter { OrganizerCore.languageCode(it.lang) == lang || it.lang == lang }.take(3)) {
            val saved = runCatching {
                val raw = Stremio.get(sub.url, 20_000, 3 shl 20)
                val bytes = if (raw.size > 2 && raw[0] == 0x1f.toByte() && raw[1] == 0x8b.toByte()) java.util.zip.GZIPInputStream(raw.inputStream()).readBytes() else raw
                val ext = OrganizerCore.subtitleFormat(bytes) ?: throw IOException("not a subtitle file")
                val name = OrganizerCore.subtitleName(base, OrganizerCore.SubInfo(lang, false, false), ext) { File(dest.parentFile, it).exists() }
                File(dest.parentFile, name).writeBytes(bytes)
            }
            if (saved.isSuccess) { missing -= lang; log.add("Subtitles ($lang) for ${dest.name}"); break }
        }
        return missing
    }

    private companion object {
        /** One for the whole process: the server's engine and the one that works without it file into the same library. */
        val lock = Any()
    }
}
