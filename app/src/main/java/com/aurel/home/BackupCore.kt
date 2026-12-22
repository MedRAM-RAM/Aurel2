package com.aurel.home

import org.json.JSONArray
import org.json.JSONObject

/**
 * A backup of the user's settings, addon list and monitored titles as one JSON file. Only the settings listed in [KEYS] are saved (never a
 * token, a PIN or the library addon's secret), and a restored file can only set those keys, each with its own type.
 */
object BackupCore {
    const val FORMAT = 1

    /** Setting name to its type: b boolean, i number, s text. */
    val KEYS: Map<String, Char> = mapOf(
        "autostart" to 'b', "dynamic_color" to 'b', "library_addon" to 'b', "organize_auto" to 'b', "organize_lookup" to 'b',
        "remove_finished" to 'b', "trakt_auto" to 'b', "trakt_scrobble" to 'b', "trakt_shelves" to 'b',
        "stream_max_gb" to 'i', "stream_max_res" to 'i', "auto_update" to 's',
        "media_notices" to 'b', "trackers_auto" to 'b', "series_auto" to 'b', "series_packs" to 'b',
        "series_upgrade" to 'b', "series_pack_min_seeders" to 'i', "series_min_seeders" to 'i',
        "series_cutoff" to 'i', "series_stall_hours" to 'i',
        "appearance" to 's', "apps_dns" to 's', "language" to 's', "organize_method" to 's', "search_history" to 's',
        "subtitle_langs" to 's', "torrent_client" to 's',
        "episode_max_gb" to 'i', "release_codec" to 's', "release_blocked" to 's', "release_preferred" to 's', "release_no_hdr" to 'b', "release_original" to 'b',
        "downloads_wifi_only" to 'b', "downloads_pause_hot" to 'b', "downloads_min_battery" to 'i', "library_sort" to 's',
        "folder.dl_movies" to 's', "folder.dl_shows" to 's', "folder.movies" to 's', "folder.shows" to 's',
        "trakt_client_id" to 's', "trakt_list_slug" to 's', "watch_later" to 's',
    )

    class Addon(val url: String, val enabled: Boolean)
    class Restored(val prefs: Map<String, Any>, val addons: List<Addon>, val monitored: JSONObject)

    fun export(prefs: Map<String, Any?>, addons: List<Addon>, version: String, time: Long, monitored: JSONObject = JSONObject()): String {
        val p = JSONObject()
        for ((k, type) in KEYS) {
            val v = prefs[k] ?: continue
            if (fits(type, v)) p.put(k, v)
        }
        return JSONObject().put("app", "aurel").put("format", FORMAT).put("version", version).put("time", time).put("prefs", p)
            .put("addons", JSONArray(addons.map { JSONObject().put("url", it.url).put("enabled", it.enabled) }))
            .put("monitored", monitored).toString(1)
    }

    private fun fits(type: Char, v: Any) = when (type) { 'b' -> v is Boolean; 'i' -> v is Int || v is Long; else -> v is String }

    fun parse(text: String): Restored {
        val o = try { JSONObject(text) } catch (e: Exception) { throw IllegalArgumentException("This is not an Aurel backup.") }
        require(o.optString("app") == "aurel") { "This is not an Aurel backup." }
        require(o.optInt("format") in 1..FORMAT) { "This backup is from a newer Aurel." }
        val p = o.optJSONObject("prefs") ?: JSONObject()
        val out = LinkedHashMap<String, Any>()
        for ((k, type) in KEYS) {
            if (!p.has(k)) continue
            val v: Any = p.get(k)
            if (!fits(type, v)) continue
            if (k == "auto_update" && v !in setOf("off", "wifi", "any")) continue
            if (type == 'i') {
                val n = (v as Number).toLong()
                if (n !in 0L..Int.MAX_VALUE.toLong() || (k == "series_stall_hours" && n == 0L)) continue
                out[k] = n.toInt()
            } else out[k] = v
        }
        val a = o.optJSONArray("addons") ?: JSONArray()
        val addons = (0 until a.length()).mapNotNull { i ->
            val e = a.optJSONObject(i) ?: return@mapNotNull null
            StremioCore.normalizeUrl(e.optString("url"))?.let { Addon(it, e.optBoolean("enabled", true)) }
        }
        return Restored(out, addons.distinctBy { it.url }, o.optJSONObject("monitored") ?: JSONObject())
    }
}
