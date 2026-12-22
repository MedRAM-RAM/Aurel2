package com.aurel.home

import android.content.Context
import android.net.ConnectivityManager
import org.json.JSONObject
import java.io.File

/**
 * Pauses downloads while they should wait, and resumes exactly the ones it paused: on a mobile network,
 * with a low battery or a hot phone (the user's choices, see [HoldCore]), and always when a drive is
 * nearly full. A download the user resumes in the meantime is left alone until the wait is over.
 */
class DownloadGuard(private val ctx: Context, private val cfg: Config, paths: Paths, private val host: (String) -> String, private val log: (String) -> Unit, private val lowSpace: (String, String) -> Unit) {
    /** "client:key" → why it was paused, or [USER] for one the user started again. */
    private val held = JsonFile.of(File(paths.root, "held.json"))
    private var checkedAt = 0L
    private var spaceNoticed = false

    /** Why downloads wait now ([HoldCore]); null when they may run. */
    @Volatile var reason: String? = null
        private set

    init {
        // 1.10 and older kept a bare list, for full drives only.
        val old = File(paths.root, "space-paused.json")
        if (old.isFile) { runCatching { val a = org.json.JSONArray(old.readText()); held.edit { h -> for (i in 0 until a.length()) h.put(a.getString(i), SPACE) } }; old.delete() }
    }

    fun holds(t: Torrent) = held.peek().optString(t.id).let { it.isNotEmpty() && it != USER }

    private fun check(now: Long) {
        if (now - checkedAt < 30_000) return
        checkedAt = now
        val limits = HoldCore.Limits(cfg.downloadsWifiOnly, cfg.downloadsMinBattery, if (cfg.downloadsPauseHot) HOT_C else 0)
        val before = reason
        reason = if (limits == HoldCore.Limits()) null else Device(ctx).let { d ->
            HoldCore.reason(limits, ctx.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered, d.batteryPercent, d.charging, d.batteryTempC, before)
        }
        if (reason != before) log(reason?.let { "Downloads wait ($it)" } ?: "Downloads may run again")
    }

    /** The free space where [f] is, or would be: the nearest folder that exists. */
    fun freeAt(f: File): Long = generateSequence(f) { it.parentFile }.firstOrNull { it.exists() }?.usableSpace ?: Long.MAX_VALUE

    /** One round over the torrents of the clients that answered ([online]). */
    fun run(all: List<Torrent>, clients: List<TorrentClient>, online: Set<String>, now: Long) {
        check(now)
        val wait = reason
        val byId = clients.associateBy { it.id }
        val kept = held.peek()
        val changes = HashMap<String, String?>()
        for (t in all) {
            val k = t.id; val client = byId[t.client] ?: continue
            val was = kept.optString(k).ifEmpty { null }
            val file = t.files.firstOrNull { it.selected }?.path?.let { File(host(it)) }
            val free = if (file == null || t.complete) Long.MAX_VALUE else freeAt(file)
            val why = wait ?: SPACE.takeIf { free < LOW }
            val busy = !t.unavailable && !t.checking && !t.stopped && !t.waiting && (!t.complete || (wait != null && t.seeding))
            when {
                was == null && why != null && busy -> if (runCatching { client.pause(t) }.isSuccess) {
                    changes[k] = why
                    if (why == SPACE) {
                        log("Paused ${t.name}: only ${DownloadsCore.sizeText(free)} free")
                        if (!spaceNoticed) { lowSpace(file?.parent.orEmpty(), DownloadsCore.sizeText(free)); spaceNoticed = true }
                    }
                }
                was == USER -> if (wait == null) changes[k] = null
                was != null && !t.stopped && !t.checking -> changes[k] = if (wait != null) USER else null
                was != null && t.stopped && wait == null && free > ENOUGH -> if (runCatching { client.resume(t) }.isSuccess) changes[k] = null
            }
        }
        val present = all.map { it.id }.toSet()
        for (k in kept.keys()) if (k.substringBefore(':') in online && k !in present) changes[k] = null
        if (changes.isNotEmpty()) held.edit { h: JSONObject -> changes.forEach { (k, v) -> if (v == null) h.remove(k) else h.put(k, v) } }
        if (held.peek().keys().asSequence().none { held.peek().optString(it) == SPACE }) spaceNoticed = false
    }

    private companion object {
        const val SPACE = "space"
        const val USER = "user"
        const val HOT_C = 45
        const val LOW = 1L shl 30
        const val ENOUGH = 2L shl 30
    }
}
