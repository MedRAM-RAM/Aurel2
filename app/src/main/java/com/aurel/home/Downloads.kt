package com.aurel.home

import android.util.Base64
import com.aurel.home.DownloadsCore.AddOptions
import com.aurel.home.DownloadsCore.Item
import com.aurel.home.DownloadsCore.Kind
import com.aurel.home.DownloadsCore.LinkType
import com.aurel.home.DownloadsCore.ParsedLink
import com.aurel.home.DownloadsCore.State
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * One download manager over the two engines Aurel installs: aria2 (direct links over HTTP, HTTPS, FTP,
 * SFTP, Metalink, and torrents) and qBittorrent (torrents). Everything here blocks on the network:
 * call it from a background thread. aria2 is polled with one batched RPC call, qBittorrent with two.
 */
class DownloadHub(private val apps: Apps, private val alpine: Alpine, private val cfg: Config, private val hostPath: (String) -> File,
                  /** Told the client and key of a download the user takes off the list. */ private val removed: (String, String) -> Unit = { _, _ -> }) {
    data class ClientInfo(val id: String, val name: String, val installed: Boolean, val running: Boolean)
    data class Snapshot(val items: List<Item>, val down: Long, val up: Long, val clients: List<ClientInfo>)
    data class FileEntry(val index: Int, val path: String, val size: Long, val done: Long, val selected: Boolean)
    data class Details(
        val files: List<FileEntry>,
        val trackers: List<String>,
        /** Direct downloads: the addresses it is fetched from. */
        val sources: List<String>,
        val peers: Int,
        val seeds: Int,
        /** Bytes per second, 0 for none. */
        val downLimit: Long,
        val comment: String,
        val connections: Int,
    )
    data class Limits(val down: Long, val up: Long, val concurrent: Int)
    data class AddResult(val added: Int, val failed: List<String>)

    private val aria get() = Aria2(alpine.root)
    private val qbt = QBittorrent()
    private val httpNames = ConcurrentHashMap<String, String>()

    fun installed(id: String) = apps.installed().any { it.id == id }

    // --- reading ------------------------------------------------------------------------------

    fun snapshot(): Snapshot {
        val clients = mutableListOf<ClientInfo>()
        val items = mutableListOf<Item>()
        var down = 0L; var up = 0L
        if (installed("aria2")) {
            val r = runCatching { ariaSnapshot() }
            clients += ClientInfo("aria2", "aria2", true, r.isSuccess)
            r.getOrNull()?.let { items += it.items; down += it.down; up += it.up }
        } else clients += ClientInfo("aria2", "aria2", false, false)
        if (installed("qbittorrent")) {
            val r = runCatching { qbitSnapshot() }
            clients += ClientInfo("qbittorrent", "qBittorrent", true, r.isSuccess)
            r.getOrNull()?.let { items += it.items; down += it.down; up += it.up }
        } else clients += ClientInfo("qbittorrent", "qBittorrent", false, false)
        return Snapshot(items, down, up, clients)
    }

    private val ARIA_KEYS = JSONArray(listOf("gid", "status", "totalLength", "completedLength", "uploadLength", "downloadSpeed", "uploadSpeed",
        "connections", "numSeeders", "seeder", "errorMessage", "errorCode", "dir", "bittorrent", "infoHash", "followedBy", "verifyIntegrityPending", "numPieces"))

    private fun ariaSnapshot(): Snapshot {
        val tok = aria.token()
        fun call(m: String, vararg p: Any) = JSONObject().put("methodName", m).put("params", JSONArray().put(tok).apply { p.forEach { put(it) } })
        val batch = JSONArray().put(call("aria2.getGlobalStat")).put(call("aria2.tellActive", ARIA_KEYS))
            .put(call("aria2.tellWaiting", 0, 1000, ARIA_KEYS)).put(call("aria2.tellStopped", -1, 500, ARIA_KEYS))
        val answer = aria.multicall(batch)
        fun part(i: Int): Any? = answer.opt(i).let { if (it is JSONArray) it.opt(0) else throw IOException((it as? JSONObject)?.optString("message") ?: "aria2 error") }
        val stat = part(0) as JSONObject
        val items = mutableListOf<Item>()
        var queue = 0
        for (i in 1..3) {
            val arr = part(i) as? JSONArray ?: continue
            for (k in 0 until arr.length()) {
                val o = arr.getJSONObject(k)
                if ((o.optJSONArray("followedBy")?.length() ?: 0) > 0) continue // the metadata step of a magnet
                if (o.optString("status") == "removed") continue // gone, until aria2 drops its record
                items += ariaItem(o, queue++)
            }
        }
        // Direct downloads have no name of their own: ask aria2 once for the file it will write.
        val unnamed = items.filter { it.kind == Kind.HTTP && it.name.isEmpty() }
        if (unnamed.isNotEmpty()) {
            val names = JSONArray()
            unnamed.forEach { names.put(call("aria2.getFiles", it.key)) }
            val got = runCatching { aria.multicall(names) }.getOrNull()
            unnamed.forEachIndexed { n, it ->
                val files = (got?.opt(n) as? JSONArray)?.opt(0) as? JSONArray
                val path = files?.optJSONObject(0)?.optString("path").orEmpty()
                val uri = files?.optJSONObject(0)?.optJSONArray("uris")?.optJSONObject(0)?.optString("uri").orEmpty()
                val name = path.substringAfterLast('/').ifEmpty { if (uri.isNotEmpty()) DownloadsCore.displayName(uri) else "" }
                if (name.isNotEmpty()) httpNames[it.key] = name
            }
        }
        val named = items.map { if (it.kind == Kind.HTTP && it.name.isEmpty()) it.copy(name = httpNames[it.key] ?: it.key) else it }
        return Snapshot(named, stat.optString("downloadSpeed").toLongOrNull() ?: 0, stat.optString("uploadSpeed").toLongOrNull() ?: 0, emptyList())
    }

    private fun ariaItem(o: JSONObject, queue: Int): Item {
        val gid = o.getString("gid")
        val total = o.optString("totalLength").toLongOrNull() ?: 0
        val done = o.optString("completedLength").toLongOrNull() ?: 0
        val speed = o.optString("downloadSpeed").toLongOrNull() ?: 0
        val bt = o.optJSONObject("bittorrent")
        val torrent = bt != null || o.has("infoHash")
        val hasMeta = !torrent || bt?.optJSONObject("info") != null
        val status = o.optString("status")
        val state = DownloadsCore.ariaState(status, o.optString("seeder") == "true" || (torrent && total > 0 && done >= total && status == "active"), hasMeta, o.optString("verifyIntegrityPending") == "true")
        val name = bt?.optJSONObject("info")?.optString("name")?.takeIf { it.isNotEmpty() } ?: if (torrent) (o.optString("infoHash").take(8).ifEmpty { gid }) else (httpNames[gid] ?: "")
        val err = o.optString("errorMessage").takeIf { state == State.ERROR && it.isNotEmpty() }
        return Item("aria2", gid, name, if (torrent) Kind.TORRENT else Kind.HTTP, state, total, done, speed, o.optString("uploadSpeed").toLongOrNull() ?: 0,
            if (state == State.ACTIVE && speed > 0 && total > done) (total - done) / speed else -1, o.optInt("connections"), o.optInt("numSeeders"),
            o.optString("uploadLength").toLongOrNull() ?: 0, o.optString("dir"), err, null, 0L, queue, 0)
    }

    private fun qbitSnapshot(): Snapshot {
        val arr = JSONArray(TorrentClients.request("$QBT/torrents/info", timeoutMs = 5000))
        val info = runCatching { JSONObject(TorrentClients.request("$QBT/transfer/info", timeoutMs = 3000)) }.getOrNull()
        val items = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val state = DownloadsCore.qbitState(o.optString("state"))
            val eta = o.optLong("eta", -1).let { if (it < 0 || it >= 8640000) -1 else it }
            Item("qbittorrent", o.getString("hash"), o.optString("name"), Kind.TORRENT, state, o.optLong("size"), o.optLong("completed"),
                o.optLong("dlspeed"), o.optLong("upspeed"), eta, o.optInt("num_leechs") + o.optInt("num_seeds"), o.optInt("num_seeds"),
                o.optLong("uploaded"), o.optString("save_path").trimEnd('/'), o.optString("state").takeIf { state == State.ERROR }, o.optString("magnet_uri").ifEmpty { null },
                o.optLong("added_on"), o.optInt("priority"), 0)
        }
        return Snapshot(items, info?.optLong("dl_info_speed") ?: 0, info?.optLong("up_info_speed") ?: 0, emptyList())
    }

    fun details(item: Item): Details = if (item.client == "aria2") ariaDetails(item) else qbitDetails(item)

    private fun ariaDetails(item: Item): Details {
        val s = aria.call("aria2.tellStatus", item.key, JSONArray(listOf("files", "bittorrent", "connections", "numSeeders"))) as JSONObject
        val filesArr = s.optJSONArray("files") ?: JSONArray()
        val dir = item.dir.trimEnd('/') + "/"
        val files = (0 until filesArr.length()).map { i ->
            val f = filesArr.getJSONObject(i)
            val path = f.optString("path")
            FileEntry(f.optString("index").toIntOrNull()?.minus(1) ?: i, path.removePrefix(dir), f.optString("length").toLongOrNull() ?: 0,
                f.optString("completedLength").toLongOrNull() ?: 0, f.optString("selected") != "false")
        }.filter { !it.path.startsWith("[METADATA]") }
        val sources = (0 until filesArr.length()).flatMap { i ->
            val u = filesArr.getJSONObject(i).optJSONArray("uris") ?: JSONArray()
            (0 until u.length()).map { u.getJSONObject(it).optString("uri") }
        }.distinct().take(8)
        val trackers = mutableListOf<String>()
        s.optJSONObject("bittorrent")?.optJSONArray("announceList")?.let { l ->
            for (i in 0 until l.length()) { val t = l.optJSONArray(i); if (t != null) for (k in 0 until t.length()) trackers += t.getString(k) }
        }
        val opt = runCatching { aria.call("aria2.getOption", item.key) as JSONObject }.getOrNull()
        return Details(files, trackers.distinct().take(20), sources, s.optInt("connections"), s.optInt("numSeeders"),
            opt?.optString("max-download-limit")?.toLongOrNull() ?: 0, s.optJSONObject("bittorrent")?.optString("comment").orEmpty(), s.optInt("connections"))
    }

    private fun qbitDetails(item: Item): Details {
        val h = item.key
        val files = JSONArray(TorrentClients.request("$QBT/torrents/files?hash=$h")).let { a ->
            (0 until a.length()).map { i ->
                val f = a.getJSONObject(i)
                val size = f.optLong("size")
                FileEntry(f.optInt("index", i), f.optString("name"), size, (size * f.optDouble("progress", 0.0)).toLong(), f.optInt("priority", 1) > 0)
            }
        }
        val trackers = runCatching { JSONArray(TorrentClients.request("$QBT/torrents/trackers?hash=$h")).let { a -> (0 until a.length()).map { a.getJSONObject(it).optString("url") }.filter { it.startsWith("http") || it.startsWith("udp") } } }.getOrDefault(emptyList())
        val p = runCatching { JSONObject(TorrentClients.request("$QBT/torrents/properties?hash=$h")) }.getOrNull()
        return Details(files, trackers.take(20), emptyList(), p?.optInt("peers") ?: 0, p?.optInt("seeds") ?: 0, (p?.optLong("dl_limit") ?: 0).coerceAtLeast(0),
            p?.optString("comment").orEmpty(), p?.optInt("nb_connections") ?: 0)
    }

    // --- adding -------------------------------------------------------------------------------

    private fun torrentClient(): String? {
        val choice = cfg.torrentClient
        val a = installed("aria2"); val q = installed("qbittorrent")
        return when (choice) { "aria2" -> if (a) "aria2" else if (q) "qbittorrent" else null; "qbittorrent" -> if (q) "qbittorrent" else if (a) "aria2" else null; else -> if (q) "qbittorrent" else if (a) "aria2" else null }
    }

    private fun ariaOptions(o: AddOptions, single: Boolean, torrent: Boolean, name: String): JSONObject {
        val opt = JSONObject().put("dir", DownloadsCore.dirFor(o.dir, name, torrent))
        if (torrent) opt.put("bt-tracker", TrackersCore.ariaList())
        if (o.paused) opt.put("pause", "true")
        if (o.maxSpeed > 0) opt.put("max-download-limit", o.maxSpeed.toString())
        if (o.seedRatio > 0) opt.put("seed-ratio", o.seedRatio.toString())
        if (!torrent) {
            val c = o.connections.coerceIn(1, 16)
            opt.put("split", c.toString()).put("max-connection-per-server", c.toString()).put("min-split-size", "4M").put("continue", "true")
            if (single) DownloadsCore.safeFileName(o.out)?.let { opt.put("out", it) }
            if (o.referer.isNotBlank()) opt.put("referer", o.referer.trim())
            if (o.userAgent.isNotBlank()) opt.put("user-agent", o.userAgent.trim())
            if (o.user.isNotBlank()) opt.put("http-user", o.user).put("http-passwd", o.password).put("ftp-user", o.user).put("ftp-passwd", o.password)
            val headers = DownloadsCore.headerLines(o) + (if (o.cookie.isNotBlank()) listOf("Cookie: ${o.cookie.trim()}") else emptyList())
            if (headers.isNotEmpty()) opt.put("header", JSONArray(headers))
        }
        return opt
    }

    /** Adds each link to the right engine; links an engine refuses are reported with the reason, the rest go on. */
    fun add(links: List<ParsedLink>, o: AddOptions): AddResult {
        var added = 0
        val failed = mutableListOf<String>()
        val single = links.size == 1
        for (l in links) {
            try {
                val torrent = DownloadsCore.isTorrentLike(l.type)
                if (torrent) {
                    val client = torrentClient() ?: throw IOException("Install aria2 or qBittorrent first")
                    if (client == "aria2") aria.call("aria2.addUri", JSONArray().put(l.link), ariaOptions(o, single, true, DownloadsCore.displayName(l.link)))
                    else qbitAdd(l.link, o)
                } else {
                    if (!installed("aria2")) throw IOException("Direct downloads need aria2: install it first")
                    aria.call("aria2.addUri", JSONArray().put(l.link), ariaOptions(o, single, false, o.out.ifBlank { DownloadsCore.displayName(l.link) }))
                }
                added++
            } catch (e: Exception) {
                failed += "${DownloadsCore.displayName(l.link).take(60)}: ${e.message ?: e.javaClass.simpleName}"
            }
        }
        return AddResult(added, failed)
    }

    /** A .torrent or .metalink file from the phone. */
    fun addFile(name: String, bytes: ByteArray, o: AddOptions): AddResult {
        val lower = name.lowercase()
        return try {
            if (lower.endsWith(".torrent")) {
                val client = torrentClient() ?: throw IOException("Install aria2 or qBittorrent first")
                if (client == "aria2") aria.call("aria2.addTorrent", Base64.encodeToString(bytes, Base64.NO_WRAP), JSONArray(), ariaOptions(o, false, true, name.removeSuffix(".torrent")))
                else qbitUpload(name, bytes, o)
            } else if (lower.endsWith(".metalink") || lower.endsWith(".meta4")) {
                if (!installed("aria2")) throw IOException("Direct downloads need aria2: install it first")
                aria.call("aria2.addMetalink", Base64.encodeToString(bytes, Base64.NO_WRAP), ariaOptions(o, false, false, name))
            } else throw IOException("Not a .torrent or .metalink file")
            AddResult(1, emptyList())
        } catch (e: Exception) { AddResult(0, listOf("$name: ${e.message ?: e.javaClass.simpleName}")) }
    }

    private fun qbitAdd(link: String, o: AddOptions) {
        TorrentClients.qbitTrackers(QBT)
        val answer = TorrentClients.request("$QBT/torrents/add", TorrentClients.form("urls" to TrackersCore.withTrackers(link), "savepath" to DownloadsCore.dirFor(o.dir, DownloadsCore.displayName(link), true),
            "paused" to o.paused.toString(), "stopped" to o.paused.toString(), *(if (o.maxSpeed > 0) arrayOf("dlLimit" to o.maxSpeed.toString()) else emptyArray()),
            *(if (o.seedRatio > 0) arrayOf("ratioLimit" to o.seedRatio.toString()) else emptyArray())))
        if (answer.trim().startsWith("Fails", ignoreCase = true)) throw IOException("qBittorrent refused it")
    }

    private fun qbitUpload(name: String, bytes: ByteArray, o: AddOptions) {
        TorrentClients.qbitTrackers(QBT)
        val boundary = "----aurel" + System.nanoTime()
        val c = URL("$QBT/torrents/add").openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 15000; c.requestMethod = "POST"; c.doOutput = true
        c.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        c.setRequestProperty("Referer", "http://127.0.0.1:8081/")
        try {
            c.outputStream.use { out ->
                fun field(k: String, v: String) = out.write("--$boundary\r\nContent-Disposition: form-data; name=\"$k\"\r\n\r\n$v\r\n".toByteArray())
                field("savepath", DownloadsCore.dirFor(o.dir, name.removeSuffix(".torrent"), true)); field("paused", o.paused.toString()); field("stopped", o.paused.toString())
                out.write("--$boundary\r\nContent-Disposition: form-data; name=\"torrents\"; filename=\"${name.replace('"', '_')}\"\r\nContent-Type: application/x-bittorrent\r\n\r\n".toByteArray())
                out.write(bytes); out.write("\r\n--$boundary--\r\n".toByteArray())
            }
            val code = c.responseCode
            val text = (if (code < 400) c.inputStream else c.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            if (code >= 400 || text.trim().startsWith("Fails", true)) throw IOException("qBittorrent refused it")
        } finally { c.disconnect() }
    }

    // --- one download -------------------------------------------------------------------------

    private fun qform(vararg p: Pair<String, String>) = TorrentClients.form(*p)

    private fun qbitCmd(vararg names: String, args: Array<Pair<String, String>>) {
        // qBittorrent 5 renamed pause/resume to stop/start; try the new name first, then the old.
        var last: Exception? = null
        for (n in names) { try { TorrentClients.request("$QBT/torrents/$n", qform(*args)); return } catch (e: Exception) { last = e } }
        throw last ?: IOException("qBittorrent failed")
    }

    fun pause(i: Item) { if (i.client == "aria2") aria.call("aria2.forcePause", i.key) else qbitCmd("stop", "pause", args = arrayOf("hashes" to i.key)) }

    fun resume(i: Item) {
        if (i.client == "aria2") aria.call("aria2.unpause", i.key) else qbitCmd("start", "resume", args = arrayOf("hashes" to i.key))
    }

    /** Starts it now, ahead of the queue. */
    fun startNow(i: Item) {
        if (i.client == "aria2") {
            runCatching { aria.call("aria2.changePosition", i.key, 0, "POS_SET") }
            if (i.state == State.PAUSED) aria.call("aria2.unpause", i.key)
        } else { runCatching { TorrentClients.request("$QBT/torrents/topPrio", qform("hashes" to i.key)) }; qbitCmd("start", "resume", args = arrayOf("hashes" to i.key)); runCatching { TorrentClients.request("$QBT/torrents/setForceStart", qform("hashes" to i.key, "value" to "true")) } }
    }

    fun recheck(i: Item) { if (i.client == "qbittorrent") TorrentClients.request("$QBT/torrents/recheck", qform("hashes" to i.key)) }

    /** Tries a failed download again: from its magnet for a torrent, else from its first address. */
    fun retry(i: Item) {
        if (i.client == "qbittorrent") { recheck(i); resume(i); return }
        val options = JSONObject().put("dir", i.dir.ifEmpty { DownloadsCore.DEFAULT_DIR })
        val hash = if (i.kind == Kind.TORRENT) (aria.call("aria2.tellStatus", i.key, JSONArray(listOf("infoHash"))) as? JSONObject)?.optString("infoHash").orEmpty() else ""
        val link = if (i.kind == Kind.TORRENT) hash.takeIf { it.isNotEmpty() }?.let { "magnet:?xt=urn:btih:$it" }
            else (aria.call("aria2.getFiles", i.key) as? JSONArray)?.optJSONObject(0)?.objects("uris")?.map { it.optString("uri") }?.firstOrNull { it.isNotEmpty() }
        if (link == null) throw IOException("The address is no longer known: add it again")
        // aria2 refuses a torrent it still has a record of.
        drop(i, false)
        if (i.kind == Kind.TORRENT) options.put("bt-tracker", TrackersCore.ariaList()).put("check-integrity", "true") else options.put("continue", "true")
        aria.call("aria2.addUri", JSONArray().put(link), options)
    }

    /** Takes a download off the list, as the user asked. */
    fun remove(i: Item, deleteFiles: Boolean) { drop(i, deleteFiles); if (i.state != State.COMPLETE) removed(i.client, i.key) }

    private fun drop(i: Item, deleteFiles: Boolean) {
        if (i.client == "qbittorrent") { TorrentClients.request("$QBT/torrents/delete", qform("hashes" to i.key, "deleteFiles" to deleteFiles.toString())); return }
        val paths = if (deleteFiles) filePaths(i) else emptyList()
        if (i.state == State.COMPLETE || i.state == State.ERROR) runCatching { aria.call("aria2.removeDownloadResult", i.key) }
        else {
            runCatching { aria.call("aria2.forceRemove", i.key) }
            // aria2 moves a removed download to its results a moment later; only then can the record go.
            var tries = 0
            while (tries < 4 && runCatching { aria.call("aria2.removeDownloadResult", i.key) }.isFailure) Thread.sleep(150L * ++tries)
        }
        httpNames.remove(i.key)
        for (p in paths) {
            val f = hostPath(p)
            f.delete(); File(f.path + ".aria2").delete()
            var d = f.parentFile
            val root = hostPath(DownloadsCore.DEFAULT_DIR)
            while (d != null && d != root && d.path.startsWith(root.path) && d.list()?.isEmpty() == true) { d.delete(); d = d.parentFile }
        }
    }

    private fun filePaths(i: Item): List<String> {
        val files = runCatching { aria.call("aria2.getFiles", i.key) as JSONArray }.getOrNull() ?: return emptyList()
        return (0 until files.length()).map { files.getJSONObject(it).optString("path") }.filter { it.startsWith("/media/") }
    }

    enum class Move { TOP, UP, DOWN, BOTTOM }

    fun move(i: Item, to: Move) {
        if (i.client == "aria2") when (to) {
            Move.TOP -> aria.call("aria2.changePosition", i.key, 0, "POS_SET")
            Move.UP -> aria.call("aria2.changePosition", i.key, -1, "POS_CUR")
            Move.DOWN -> aria.call("aria2.changePosition", i.key, 1, "POS_CUR")
            Move.BOTTOM -> aria.call("aria2.changePosition", i.key, 0, "POS_END")
        } else {
            queueing()
            TorrentClients.request("$QBT/torrents/" + when (to) { Move.TOP -> "topPrio"; Move.UP -> "increasePrio"; Move.DOWN -> "decreasePrio"; Move.BOTTOM -> "bottomPrio" }, qform("hashes" to i.key))
        }
    }

    /** qBittorrent has places in a queue only while its queue is on: it goes on with the first use of it. */
    private fun queueing(concurrent: Int? = null) {
        val now = JSONObject(TorrentClients.request("$QBT/app/preferences"))
        val o = JSONObject()
        if (!now.optBoolean("queueing_enabled")) o.put("queueing_enabled", true).put("max_active_uploads", 5).put("dont_count_slow_torrents", true)
        val n = concurrent ?: if (o.length() > 0) 5 else return
        o.put("max_active_downloads", n).put("max_active_torrents", n + 5)
        TorrentClients.request("$QBT/app/setPreferences", qform("json" to o.toString()))
    }

    /** [bytesPerSecond] 0 removes the limit. */
    fun setLimit(i: Item, bytesPerSecond: Long) {
        if (i.client == "aria2") aria.call("aria2.changeOption", i.key, JSONObject().put("max-download-limit", bytesPerSecond.toString()))
        else TorrentClients.request("$QBT/torrents/setDownloadLimit", qform("hashes" to i.key, "limit" to bytesPerSecond.toString()))
    }

    /** Downloads only the files in [indices] (0-based). */
    fun selectFiles(i: Item, indices: Set<Int>, count: Int) {
        if (indices.isEmpty()) throw IOException("Pick at least one file")
        if (i.client == "aria2") {
            val wasActive = i.state == State.ACTIVE || i.state == State.WAITING
            if (wasActive) runCatching { aria.call("aria2.forcePause", i.key) }
            try { aria.call("aria2.changeOption", i.key, JSONObject().put("select-file", indices.sorted().joinToString(",") { (it + 1).toString() })) }
            finally { if (wasActive) runCatching { aria.call("aria2.unpause", i.key) } }
        } else {
            val off = (0 until count).filter { it !in indices }
            if (off.isNotEmpty()) TorrentClients.request("$QBT/torrents/filePrio", qform("hash" to i.key, "id" to off.joinToString("|"), "priority" to "0"))
            TorrentClients.request("$QBT/torrents/filePrio", qform("hash" to i.key, "id" to indices.sorted().joinToString("|"), "priority" to "1"))
        }
    }

    // --- everything ---------------------------------------------------------------------------

    fun pauseAll() {
        if (installed("aria2")) runCatching { aria.call("aria2.forcePauseAll") }
        if (installed("qbittorrent")) runCatching { qbitCmd("stop", "pause", args = arrayOf("hashes" to "all")) }
    }

    fun resumeAll() {
        if (installed("aria2")) runCatching { aria.call("aria2.unpauseAll") }
        if (installed("qbittorrent")) runCatching { qbitCmd("start", "resume", args = arrayOf("hashes" to "all")) }
    }

    /** Takes finished downloads off the list; the files stay. */
    fun clearFinished(items: List<Item>) {
        for (i in items.filter { it.state == State.COMPLETE || it.state == State.ERROR }) runCatching { drop(i, false) }
    }

    fun limits(): Limits {
        if (installed("aria2")) runCatching {
            val o = aria.call("aria2.getGlobalOption") as JSONObject
            return Limits(o.optString("max-overall-download-limit").toLongOrNull() ?: 0, o.optString("max-overall-upload-limit").toLongOrNull() ?: 0,
                o.optString("max-concurrent-downloads").toIntOrNull() ?: 3)
        }
        if (installed("qbittorrent")) runCatching {
            return Limits(TorrentClients.request("$QBT/transfer/downloadLimit").trim().toLongOrNull() ?: 0, TorrentClients.request("$QBT/transfer/uploadLimit").trim().toLongOrNull() ?: 0,
                JSONObject(TorrentClients.request("$QBT/app/preferences")).let { if (it.optBoolean("queueing_enabled")) it.optInt("max_active_downloads", 5) else 20 }.coerceIn(1, 20))
        }
        return Limits(0, 0, 3)
    }

    fun setLimits(l: Limits) {
        if (installed("aria2")) runCatching {
            aria.call("aria2.changeGlobalOption", JSONObject().put("max-overall-download-limit", l.down.toString()).put("max-overall-upload-limit", l.up.toString())
                .put("max-concurrent-downloads", l.concurrent.coerceIn(1, 20).toString()))
        }
        if (installed("qbittorrent")) runCatching {
            TorrentClients.request("$QBT/transfer/setDownloadLimit", qform("limit" to l.down.toString()))
            TorrentClients.request("$QBT/transfer/setUploadLimit", qform("limit" to l.up.toString()))
            queueing(l.concurrent.coerceIn(1, 20))
        }
    }

    companion object {
        const val QBT = "http://127.0.0.1:8081/api/v2"
    }
}
