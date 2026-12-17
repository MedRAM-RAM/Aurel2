package com.aurel.home

import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date
import java.util.TimeZone

/**
 * Monitored shows, the Sonarr way: a calendar of episodes, what is wanted (and how the search is going),
 * the history with failed releases and the blocklist, and ways to import shows in bulk.
 */
class SeriesActivity : MobileActivity() {
    private val p get() = design.p
    private lateinit var content: LinearLayout
    private var tab = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tab = intent.getIntExtra("tab", 0).coerceIn(0, 3)
        val page = design.page(null, getString(R.string.series_title), null, back = true)
        val seg = design.segmented(listOf(R.string.series_chip_calendar, R.string.series_chip_wanted, R.string.series_chip_history, R.string.series_chip_import).map(::getString), tab) { tab = it; load() }
        page.addView(seg.view, design.lp(bottom = Space.SM))
        content = design.column(); page.addView(content)
        if (savedInstanceState == null) design.enter(page)
    }

    override fun onResumeUnlocked() = load()

    private fun load() {
        content.removeAllViews()
        content.addView(design.loading(getString(R.string.title_loading)))
        when (tab) { 0 -> calendar(); 1 -> wanted(); 2 -> history(); else -> importTab() }
    }

    private fun fail(e: Throwable) {
        content.removeAllViews()
        content.addView(design.state(Icon.Alert, getString(R.string.discover_failed), e.text(), tone = Tone.Error))
    }

    private fun open(id: String, name: String, poster: String = "") =
        startActivity(Intent(this, TitleActivity::class.java).putExtra("type", "series").putExtra("id", id).putExtra("name", name).putExtra("poster", poster))

    private fun utc(ms: Long) = DateFormat.getDateInstance(DateFormat.MEDIUM).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms))
    private fun code(s: Int, e: Int) = "S%02dE%02d".format(s, e)

    private fun statusText(st: String) = getString(when (st) {
        "have" -> R.string.series_st_have; "upgradable" -> R.string.series_st_upgrade; "downloading" -> R.string.series_st_downloading
        "wanted" -> R.string.series_st_wanted; "unaired" -> R.string.series_st_unaired; else -> R.string.series_st_unmonitored
    })

    private fun statusIcon(st: String) = when (st) {
        "have" -> Icon.Check; "upgradable" -> Icon.Refresh; "downloading" -> Icon.Download; "wanted" -> Icon.Search; "unaired" -> Icon.Clock; else -> Icon.Bookmark
    }

    private fun lastText(last: String?) = getString(when (last) {
        "none" -> R.string.series_last_none; "unsuitable" -> R.string.series_last_unsuitable; "noclient" -> R.string.series_last_noclient
        "noaddon" -> R.string.series_last_noaddon; "error" -> R.string.series_last_error; "grabbed" -> R.string.series_last_grabbed
        "busy" -> R.string.series_last_busy; else -> R.string.series_not_looked
    })

    private fun serverBanner() {
        if (MediaHost.instance == null) content.addView(design.banner(Tone.Warning, Icon.Server, getString(R.string.series_server_off)).view, design.lp(bottom = Space.MD))
    }

    // --- calendar ---------------------------------------------------------------------------------

    private fun calendar() = mediaCall("GET", "series/calendar", mapOf("back" to "7", "ahead" to "30")) { r ->
        r.onFailure(::fail)
        r.onSuccess { o ->
            content.removeAllViews(); serverBanner()
            val entries = o.getJSONArray("entries").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
            if (entries.isEmpty()) { content.addView(design.state(Icon.Calendar, getString(R.string.series_cal_empty), getString(R.string.series_cal_empty_body)), design.lp(top = Space.LG)); return@onSuccess }
            val today = SeriesCore.day(o.getLong("now")); val tomorrow = SeriesCore.day(o.getLong("now") + SeriesCore.DAY)
            for ((day, list) in entries.groupBy { it.getString("day") }) {
                val title = when (day) { today -> getString(R.string.series_today); tomorrow -> getString(R.string.series_tomorrow); else -> utc(list.first().getLong("released")) }
                val g = design.group(content, title)
                for (e in list) g.item(design.listRow(statusIcon(e.getString("status")), "${e.getString("name")} · ${code(e.getInt("season"), e.getInt("episode"))}",
                    e.optString("title").takeIf { it.isNotEmpty() }, Trailing.None, value = statusText(e.getString("status"))) { open(e.getString("id"), e.getString("name"), e.optString("poster")) }.view)
            }
        }
    }

    // --- wanted -----------------------------------------------------------------------------------

    private fun wanted() = mediaCall("GET", "series/wanted") { r ->
        r.onFailure(::fail)
        r.onSuccess { o ->
            content.removeAllViews(); serverBanner()
            if (!o.optBoolean("auto")) content.addView(design.banner(Tone.Warning, Icon.Alert, getString(R.string.series_wanted_auto_off)).view, design.lp(bottom = Space.MD))
            val items = o.getJSONArray("wanted").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
            if (items.isEmpty()) { content.addView(design.state(Icon.Check, getString(R.string.series_wanted_empty), getString(R.string.series_wanted_empty_body)), design.lp(top = Space.LG)); return@onSuccess }
            content.addView(design.button(getString(R.string.series_wanted_all), ButtonKind.Tonal, Icon.Search) {
                mediaCall("POST", "series/search", body = JSONObject()) { res ->
                    res.onSuccess { design.snackbar(getString(R.string.series_searching, it.optInt("queued"))) }.onFailure { e -> design.snackbar(e.text(), long = true) }
                }
            }, design.lp(bottom = Space.SM))
            for ((name, list) in items.groupBy { it.getString("name") }) {
                val g = design.group(content, name)
                for (e in list) {
                    val upgrade = e.optBoolean("upgrade")
                    val date = e.optLong("released").takeIf { it > 0 }?.let(::utc)
                    val tries = e.optInt("tries").takeIf { it > 0 }?.let { getString(R.string.series_wanted_tries, it) }
                    val row = design.listRow(if (upgrade) Icon.Refresh else Icon.Search, "${code(e.getInt("season"), e.getInt("episode"))} · ${e.optString("title")}",
                        listOfNotNull(date, if (upgrade) getString(R.string.series_wanted_upgrade) else lastText(e.optString("last").takeIf { it != "null" && it.isNotEmpty() }), tries).joinToString(" · "), Trailing.None) {
                        open(e.getString("id"), e.getString("name"), e.optString("poster"))
                    }
                    row.end.addView(design.button(getString(R.string.series_ep_search), ButtonKind.Text, compact = true) {
                        mediaCall("POST", "series/search", body = JSONObject().put("id", e.getString("id")).put("season", e.getInt("season")).put("episode", e.getInt("episode"))) { res ->
                            res.onSuccess { design.snackbar(getString(R.string.series_searching, it.optInt("queued"))) }.onFailure { x -> design.snackbar(x.text(), long = true) }
                        }
                    })
                    g.item(row.view)
                }
            }
        }
    }

    // --- history and blocklist ---------------------------------------------------------------------

    private fun history() = mediaCall("GET", "series/history") { r ->
        r.onFailure(::fail)
        r.onSuccess { o ->
            content.removeAllViews()
            val hist = o.getJSONArray("history").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
            val block = o.getJSONArray("blocklist").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
            if (hist.isEmpty() && block.isEmpty()) { content.addView(design.state(Icon.Clock, getString(R.string.series_hist_empty), getString(R.string.series_hist_empty_body)), design.lp(top = Space.LG)); return@onSuccess }
            if (hist.isNotEmpty()) {
                val g = design.group(content)
                for (h in hist) {
                    val label = if (h.optBoolean("pack")) (if (h.isNull("season")) getString(R.string.lib_whole_show) else getString(R.string.title_season, h.optInt("season")))
                        else if (h.isNull("season") || h.isNull("episode")) "" else code(h.optInt("season"), h.optInt("episode"))
                    val reason = h.optString("reason").takeIf { it != "null" && it.isNotEmpty() }?.let { reasonText(it) }
                    val detail = listOfNotNull(h.optString("quality").ifEmpty { null }, h.optString("release").ifEmpty { null }, reason, if (h.optBoolean("auto")) getString(R.string.series_hist_auto) else null).joinToString(" · ")
                    val (tone, text) = when (h.optString("state")) {
                        "downloading" -> Tone.Warning to R.string.lib_state_downloading; "downloaded" -> Tone.Primary to R.string.lib_state_soon
                        "organized" -> Tone.Success to R.string.lib_state_done; "failed" -> Tone.Error to R.string.lib_state_failed; else -> Tone.Neutral to R.string.lib_state_removed
                    }
                    val row = design.listRow(null, "${h.optString("name")}  $label", detail, Trailing.None) { open(h.optString("imdb"), h.optString("name"), h.optString("poster")) }
                    row.end.addView(design.pill(getString(text), tone).view, design.lp(-2, -2, start = Space.SM))
                    g.item(row.view)
                }
            }
            if (block.isNotEmpty()) {
                val g = design.group(content, getString(R.string.series_blocklist), getString(R.string.series_blocklist_body))
                for (b in block) {
                    val row = design.listRow(Icon.Stop, b.optString("release").ifEmpty { b.optString("hash") }, listOfNotNull(b.optString("name"), reasonText(b.optString("reason"))).joinToString(" · "), Trailing.None)
                    row.end.addView(design.button(getString(R.string.series_allow_again), ButtonKind.Text, compact = true) {
                        mediaCall("POST", "series/blocklist/remove", body = JSONObject().put("hash", b.optString("hash")).put("id", b.optString("id"))) { res -> res.onSuccess { load() }.onFailure { e -> design.snackbar(e.text()) } }
                    })
                    g.item(row.view)
                }
            }
        }
    }

    private fun reasonText(r: String) = when (r) {
        "stalled" -> getString(R.string.series_reason_stalled); "missing" -> getString(R.string.series_reason_missing); "removed" -> getString(R.string.series_reason_removed); else -> r
    }

    // --- import -----------------------------------------------------------------------------------

    private fun importTab() = mediaCall("GET", "series/list") { r ->
        r.onFailure(::fail)
        r.onSuccess { o ->
            content.removeAllViews()
            val g = design.group(content)
            g.item(design.listRow(Icon.Folder, getString(R.string.series_import_library), getString(R.string.series_import_library_body)) { importLibrary() }.view)
            g.item(design.listRow(Icon.Layers, getString(R.string.series_import_catalog), getString(R.string.series_import_catalog_body)) { importCatalog() }.view)
            val lists = o.getJSONArray("lists").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
            if (lists.isNotEmpty()) {
                val lg = design.group(content, getString(R.string.series_import_followed))
                for (l in lists) lg.item(design.listRow(Icon.Bookmark, l.optString("name"), getString(R.string.series_import_follow_body), Trailing.None) {
                    design.confirm(getString(R.string.series_import_unfollow, l.optString("name")), null, getString(R.string.series_stop), destructive = true) {
                        mediaCall("POST", "series/lists/remove", body = JSONObject().put("url", l.optString("url")).put("catalog", l.optString("catalog"))) { res -> res.onSuccess { load() }.onFailure { e -> design.snackbar(e.text()) } }
                    }
                }.view)
            }
        }
    }

    private fun importLibrary() {
        val s = design.sheet(getString(R.string.series_import_library))
        s.body.addView(design.loading(getString(R.string.series_import_loading)))
        s.show()
        mediaCall("GET", "series/import/library") { r ->
            s.body.removeAllViews()
            r.onFailure { s.body.addView(design.text(it.text(), TypeStyle.BodyMedium, p.error)); s.done() }
            r.onSuccess { o ->
                val shows = o.getJSONArray("shows")
                if (shows.length() == 0) { s.body.addView(design.state(Icon.Check, getString(R.string.series_import_none), getString(R.string.series_import_none_body))); s.done(); return@onSuccess }
                val g = design.group(s.body)
                for (i in 0 until shows.length()) shows.getJSONObject(i).let { m ->
                    g.item(design.listRow(null, m.optString("name") + m.optInt("year", 0).takeIf { it > 0 }?.let { " ($it)" }.orEmpty(), null, Trailing.None).view)
                }
                s.actions(getString(R.string.series_import_n, shows.length())) {
                    design.chooseMonitor(getString(R.string.series_import_library), getString(R.string.series_import_mode)) { mode -> importItems(shows, mode) }
                    true
                }
            }
        }
    }

    private fun importItems(items: JSONArray, mode: String) =
        mediaCall("POST", "series/import", body = JSONObject().put("items", items).put("monitor", mode)) { r ->
            r.onSuccess { design.snackbar(getString(R.string.series_import_queued, it.optInt("queued")), long = true) }.onFailure { design.snackbar(it.text(), long = true) }
        }

    private fun importCatalog() {
        val s = design.sheet(getString(R.string.series_import_pick))
        s.body.addView(design.loading(getString(R.string.series_import_loading)))
        s.done(); s.show()
        mediaCall("GET", "discover/catalogs") { r ->
            s.body.removeAllViews()
            r.onFailure { s.body.addView(design.text(it.text(), TypeStyle.BodyMedium, p.error)) }
            r.onSuccess { o ->
                val all = o.getJSONArray("catalogs").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.filter { it.optString("type") == "series" && !it.optBoolean("genreRequired") }
                if (all.isEmpty()) { s.body.addView(design.text(getString(R.string.series_import_no_catalogs), TypeStyle.BodyMedium, p.onSurfaceVariant)); return@onSuccess }
                val g = design.group(s.body)
                for (c in all) g.item(design.listRow(Icon.Layers, c.optString("name"), c.optString("addon"), Trailing.None) { s.close(); catalogActions(c) }.view)
            }
        }
    }

    private fun catalogActions(c: JSONObject) {
        val limit = 25
        val s = design.sheet(c.optString("name"), c.optString("addon"))
        val g = design.group(s.body)
        g.item(design.listRow(Icon.Plus, getString(R.string.series_import_once), getString(R.string.series_import_once_body, limit), Trailing.None) {
            s.close()
            design.chooseMonitor(c.optString("name"), getString(R.string.series_import_mode)) { mode ->
                design.snackbar(getString(R.string.series_import_loading))
                mediaCall("GET", "discover/browse", mapOf("type" to "series", "url" to c.optString("url"), "id" to c.optString("id"))) { r ->
                    r.onSuccess { o ->
                        val results = o.getJSONArray("results")
                        val items = JSONArray((0 until minOf(results.length(), limit)).map { results.getJSONObject(it) }.filter { it.optString("id").startsWith("tt") })
                        importItems(items, mode)
                    }.onFailure { design.snackbar(it.text(), long = true) }
                }
            }
        }.view)
        g.item(design.listRow(Icon.Bookmark, getString(R.string.series_import_follow), getString(R.string.series_import_follow_body), Trailing.None) {
            s.close()
            design.chooseMonitor(c.optString("name"), getString(R.string.series_import_mode)) { mode ->
                mediaCall("POST", "series/lists/add", body = JSONObject().put("url", c.optString("url")).put("catalog", c.optString("id")).put("name", c.optString("name")).put("monitor", mode).put("limit", limit)) { r ->
                    r.onSuccess { design.snackbar(getString(R.string.series_import_following, c.optString("name"))); load() }.onFailure { design.snackbar(it.text(), long = true) }
                }
            }
        }.view)
        s.done(); s.show()
    }
}
