package com.aurel.home

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * The torrent clients Aurel installs, behind one interface: qBittorrent's Web API (no login from
 * this phone: Aurel's install sets WebUI\LocalHostAuth=false) and aria2's JSON-RPC (with the secret
 * from its config). Paths are as the clients see them, inside Alpine ("/media/Downloads/…").
 */
interface TorrentClient {
    val id: String
    fun running(): Boolean
    /** Adds a magnet or a link into [dir] (a guest path); [fileIdx] limits a multi-file torrent to that file. Returns the client's id for it. */
    fun add(link: String, infoHash: String?, fileIdx: Int?, dir: String = TorrentClients.SAVE_DIR): String
    /** Checks every piece of a finished torrent against its hashes again (qBittorrent); a no-op where pieces are checked as they arrive. */
    fun recheck(t: Torrent) {}
    fun pause(t: Torrent)
    fun resume(t: Torrent)
    fun list(): List<Torrent>
    /** Leaves only [fileIdx] selected once the torrent's metadata is in; true when done. */
    fun selectOnly(t: Torrent, fileIdx: Int): Boolean
    fun remove(t: Torrent, deleteFiles: Boolean)
}

data class TorrentFile(val path: String, val size: Long, val done: Boolean, val selected: Boolean)

data class Torrent(
    val client: String,
    /** qBittorrent's hash or aria2's gid. */
    val key: String,
    val infoHash: String?,
    val name: String,
    val progress: Double,
    val state: String,
    val size: Long,
    val downSpeed: Long,
    val eta: Long,
    val files: List<TorrentFile>,
    val hasMetadata: Boolean,
) {
    val id get() = "$client:$key"
    val checking get() = state.startsWith("checking") || state == "moving"
    val paused get() = state == "paused" || state == "pausedDL" || state == "stoppedDL"
    /** Stopped, whether it was still downloading or already seeding. */
    val stopped get() = paused || state == "pausedUP" || state == "stoppedUP"
    val seeding get() = complete && (state == "active" || state == "uploading" || state == "stalledUP" || state == "forcedUP" || state == "queuedUP")
    val waiting get() = state == "waiting" || state == "queuedDL" || state == "allocating"
    val unavailable get() = state == "error" || state == "removed" || state == "missingFiles" || state == "unknown"
    val complete get() = hasMetadata && !checking && !unavailable &&
        files.any { it.selected } && files.none { it.selected && !it.done }

    /** Waiting for a client, a user or a disk check is not evidence of a stalled release. */
    val stallExempt get() = paused || waiting || checking || complete

    /** Deleting a torrent can erase even deselected files. Only delete fully accounted-for packs. */
    fun safeToDelete(filed: Set<String>) = complete && files.all { it.selected && it.path in filed }

    fun json(): JSONObject = JSONObject().put("client", client).put("key", key).put("infoHash", infoHash ?: JSONObject.NULL)
        .put("name", name).put("progress", progress).put("state", state).put("size", size).put("speed", downSpeed)
        .put("eta", eta).put("complete", complete)
}

object TorrentClients {
    const val SAVE_DIR = "/media/Downloads"

    /** The client to send downloads to: the user's choice, else qBittorrent if installed, else aria2. */
    fun pick(apps: Apps, alpine: Alpine, choice: String): TorrentClient? {
        val installed = apps.installed().map { it.id }.toSet()
        val qbt = if ("qbittorrent" in installed) QBittorrent() else null
        val aria = if ("aria2" in installed) Aria2(alpine.root) else null
        return when (choice) {
            "qbittorrent" -> qbt ?: aria
            "aria2" -> aria ?: qbt
            else -> qbt ?: aria
        }
    }

    fun all(apps: Apps, alpine: Alpine): List<TorrentClient> {
        val installed = apps.installed().map { it.id }.toSet()
        return listOfNotNull(if ("qbittorrent" in installed) QBittorrent() else null, if ("aria2" in installed) Aria2(alpine.root) else null)
    }

    internal fun request(url: String, body: String? = null, contentType: String = "application/x-www-form-urlencoded", timeoutMs: Int = 8000): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = timeoutMs; c.readTimeout = timeoutMs
        // qBittorrent refuses requests whose Referer/Origin doesn't match its own address.
        c.setRequestProperty("Referer", url.substringBefore("/api/") + "/")
        try {
            if (body != null) {
                c.requestMethod = "POST"; c.doOutput = true
                c.setRequestProperty("Content-Type", contentType)
                c.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = c.responseCode
            val text = (if (code < 400) c.inputStream else c.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            if (code >= 400) throw IOException("$code: ${text.take(200)}")
            return text
        } finally { c.disconnect() }
    }

    /** Asks qBittorrent to add the default trackers to every torrent (also those added from .torrent files). Best effort. */
    internal fun qbitTrackers(base: String) {
        runCatching { request("$base/app/setPreferences", form("json" to JSONObject().put("add_trackers_enabled", true).put("add_trackers", TrackersCore.qbitList()).toString())) }
    }

    internal fun form(vararg pairs: Pair<String, String>) = pairs.joinToString("&") { "${URLEncoder.encode(it.first, "UTF-8")}=${URLEncoder.encode(it.second, "UTF-8")}" }
}

class QBittorrent(private val base: String = "http://127.0.0.1:8081/api/v2") : TorrentClient {
    override val id = "qbittorrent"

    override fun running() = runCatching { TorrentClients.request("$base/app/version", timeoutMs = 2000) }.isSuccess

    override fun add(link: String, infoHash: String?, fileIdx: Int?, dir: String): String {
        TorrentClients.qbitTrackers(base)
        val pauseNow = fileIdx != null && !link.startsWith("magnet:", true)
        val answer = TorrentClients.request("$base/torrents/add", TorrentClients.form(
            "urls" to TrackersCore.withTrackers(link), "savepath" to dir, "category" to "aurel", "tags" to "aurel",
            // A stopped magnet cannot fetch the file list needed to pick a single episode.
            "paused" to pauseNow.toString(), "stopped" to pauseNow.toString(),
            *(if (fileIdx != null && !pauseNow) arrayOf("stopCondition" to "MetadataReceived") else emptyArray()),
        ))
        if (answer.trim().startsWith("Fails", ignoreCase = true)) throw IOException("qBittorrent refused the torrent")
        return infoHash?.lowercase() ?: ""
    }

    override fun list(): List<Torrent> {
        val arr = JSONArray(TorrentClients.request("$base/torrents/info"))
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val hash = o.getString("hash")
            val state = o.optString("state")
            val meta = state != "metaDL" && state != "forcedMetaDL" && o.optLong("size") > 0
            val files = if (meta) runCatching { files(hash, o.optString("save_path")) }.getOrDefault(emptyList()) else emptyList()
            Torrent(id, hash, o.optString("infohash_v1", hash).ifEmpty { hash }, o.optString("name"), o.optDouble("progress", 0.0), state,
                o.optLong("size"), o.optLong("dlspeed"), o.optLong("eta"), files, meta)
        }
    }

    private fun files(hash: String, savePath: String): List<TorrentFile> {
        val arr = JSONArray(TorrentClients.request("$base/torrents/files?hash=$hash"))
        return (0 until arr.length()).map { i ->
            val f = arr.getJSONObject(i)
            TorrentFile(savePath.trimEnd('/') + "/" + f.getString("name"), f.optLong("size"), f.optDouble("progress", 0.0) >= 1.0, f.optInt("priority", 1) > 0)
        }
    }

    override fun selectOnly(t: Torrent, fileIdx: Int): Boolean {
        if (!t.hasMetadata) return false
        val n = t.files.size
        if (fileIdx !in 0 until n) return false
        val others = (0 until n).filter { it != fileIdx }
        if (others.isNotEmpty()) TorrentClients.request("$base/torrents/filePrio", TorrentClients.form("hash" to t.key, "id" to others.joinToString("|"), "priority" to "0"))
        TorrentClients.request("$base/torrents/filePrio", TorrentClients.form("hash" to t.key, "id" to fileIdx.toString(), "priority" to "1"))
        start(t)
        return true
    }

    override fun pause(t: Torrent) {
        // qBittorrent 5 renamed pause to stop; older versions only know pause.
        runCatching { TorrentClients.request("$base/torrents/stop", TorrentClients.form("hashes" to t.key)) }
            .onFailure { TorrentClients.request("$base/torrents/pause", TorrentClients.form("hashes" to t.key)) }
    }

    override fun resume(t: Torrent) = start(t)

    override fun recheck(t: Torrent) {
        TorrentClients.request("$base/torrents/recheck", TorrentClients.form("hashes" to t.key))
    }

    private fun start(t: Torrent) {
        // qBittorrent 5 renamed resume to start; older versions only know resume.
        runCatching { TorrentClients.request("$base/torrents/start", TorrentClients.form("hashes" to t.key)) }
            .onFailure { TorrentClients.request("$base/torrents/resume", TorrentClients.form("hashes" to t.key)) }
    }

    override fun remove(t: Torrent, deleteFiles: Boolean) {
        TorrentClients.request("$base/torrents/delete", TorrentClients.form("hashes" to t.key, "deleteFiles" to deleteFiles.toString()))
    }
}

class Aria2(private val alpineRoot: File, private val url: String = "http://127.0.0.1:6800/jsonrpc") : TorrentClient {
    override val id = "aria2"

    internal fun token() = "token:" + (runCatching { File(alpineRoot, "var/lib/aria2/aria2.conf").readLines() }.getOrDefault(emptyList())
        .firstOrNull { it.startsWith("rpc-secret=") }?.substringAfter('=')?.trim().orEmpty())

    internal fun call(method: String, vararg params: Any?): Any? {
        val body = JSONObject().put("jsonrpc", "2.0").put("id", "aurel").put("method", method)
            .put("params", JSONArray().put(token()).apply { params.forEach { put(it ?: JSONObject.NULL) } })
        val answer = JSONObject(TorrentClients.request(url, body.toString(), "application/json"))
        answer.optJSONObject("error")?.let { throw IOException(it.optString("message", "aria2 error")) }
        return answer.opt("result")
    }

    /** Several calls in one request (system.multicall takes no secret of its own; each call carries [token]). */
    internal fun multicall(calls: JSONArray): JSONArray {
        val body = JSONObject().put("jsonrpc", "2.0").put("id", "aurel").put("method", "system.multicall").put("params", JSONArray().put(calls))
        val answer = JSONObject(TorrentClients.request(url, body.toString(), "application/json"))
        answer.optJSONObject("error")?.let { throw IOException(it.optString("message", "aria2 error")) }
        return answer.getJSONArray("result")
    }

    override fun running() = runCatching { call("aria2.getVersion") }.isSuccess

    override fun add(link: String, infoHash: String?, fileIdx: Int?, dir: String): String {
        val options = JSONObject().put("dir", dir).put("bt-tracker", TrackersCore.ariaList())
        if (fileIdx != null) options.put("select-file", (fileIdx + 1).toString())
        return call("aria2.addUri", JSONArray().put(link), options) as String
    }

    override fun list(): List<Torrent> {
        val all = mutableListOf<JSONObject>()
        for ((m, p) in listOf("aria2.tellActive" to emptyList<Any>(), "aria2.tellWaiting" to listOf(0, 1000), "aria2.tellStopped" to listOf(0, 1000))) {
            val arr = call(m, *p.toTypedArray()) as? JSONArray ?: continue
            for (i in 0 until arr.length()) all += arr.getJSONObject(i)
        }
        // A magnet's metadata download is followed by the real one; only the real one counts.
        return all.filter { (it.optJSONArray("followedBy")?.length() ?: 0) == 0 }.map { o ->
            val total = o.optString("totalLength").toLongOrNull() ?: 0
            val done = o.optString("completedLength").toLongOrNull() ?: 0
            val bt = o.optJSONObject("bittorrent")
            val metaOnly = bt != null && bt.optJSONObject("info") == null
            val filesArr = o.optJSONArray("files") ?: JSONArray()
            val files = (0 until filesArr.length()).map { i ->
                val f = filesArr.getJSONObject(i)
                val len = f.optString("length").toLongOrNull() ?: 0
                TorrentFile(f.optString("path"), len, len > 0 && (f.optString("completedLength").toLongOrNull() ?: 0) >= len, f.optString("selected") != "false")
            }.filter { !it.path.startsWith("[METADATA]") }
            val speed = o.optString("downloadSpeed").toLongOrNull() ?: 0
            Torrent(id, o.getString("gid"), o.optString("infoHash").ifEmpty { null }, bt?.optJSONObject("info")?.optString("name")
                ?: files.firstOrNull()?.path?.substringAfterLast('/').orEmpty(), if (total > 0) done.toDouble() / total else 0.0,
                o.optString("status"), total, speed, if (speed > 0) (total - done) / speed else -1, files, !metaOnly && total > 0)
        }
    }

    override fun pause(t: Torrent) { call("aria2.forcePause", t.key) }
    override fun resume(t: Torrent) { call("aria2.unpause", t.key) }

    /** aria2 selects files when the torrent is added ([add]'s select-file). */
    override fun selectOnly(t: Torrent, fileIdx: Int) = true

    override fun remove(t: Torrent, deleteFiles: Boolean) {
        runCatching { call("aria2.forceRemove", t.key) }
        runCatching { call("aria2.removeDownloadResult", t.key) }
        // aria2 can't delete files itself; the organizer deletes them when asked.
    }
}
