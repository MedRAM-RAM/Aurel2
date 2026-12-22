package com.aurel.home

import android.os.Bundle
import android.widget.LinearLayout
import org.json.JSONArray
import org.json.JSONObject

/**
 * What Aurel monitors, movies and shows together: a calendar of what comes out, what is wanted (and how the
 * search is going), the history with failed releases and the blocklist, and ways to add titles in bulk.
 */
class MonitoredActivity : MobileActivity() {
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

    private fun serverBanner() {
        if (MediaHost.instance == null) content.addView(design.banner(Tone.Warning, Icon.Server, getString(R.string.series_server_off)).view, design.lp(bottom = Space.MD))
    }

    // --- calendar ---------------------------------------------------------------------------------

    private fun calendar() = mediaCall("GET", "monitored/calendar", mapOf("back" to "7", "ahead" to "60")) { r ->
        r.onFailure(::fail)
        r.onSuccess { o ->
            content.removeAllViews(); serverBanner()
            val entries = o.objects("entries")
            if (entries.isEmpty()) { content.addView(design.state(Icon.Calendar, getString(R.string.series_cal_empty), getString(R.string.series_cal_empty_body)), design.lp(top = Space.LG)); return@onSuccess }
            val today = SeriesCore.day(o.getLong("now")); val tomorrow = SeriesCore.day(o.getLong("now") + SeriesCore.DAY)
            for ((day, list) in entries.groupBy { it.getString("day") }) {
                val g = design.group(content, when (day) { today -> getString(R.string.series_today); tomorrow -> getString(R.string.series_tomorrow); else -> utcDay(list.first().getLong("released")) })
                for (e in list) {
                    val movie = e.optString("type") == "movie"; val st = e.getString("status")
                    g.item(design.listRow(statusIcon(st) ?: Icon.Bookmark, if (movie) e.getString("name") else "${e.getString("name")} · ${partOf(e)}",
                        if (movie) getString(R.string.discover_movie) else e.optString("title").ifEmpty { null }, Trailing.None, value = statusText(st, movie)) { openTitle(e) }.view)
                }
            }
        }
    }

    // --- wanted -----------------------------------------------------------------------------------

    private fun search(path: String, body: JSONObject) = mediaCall("POST", path, body = body) { r ->
        r.onSuccess { o -> val n = o.optInt("queued"); design.snackbar(if (n == 0) getString(R.string.series_nothing_missing) else resources.getQuantityString(R.plurals.searching_for, n, n)) }
            .onFailure { design.snackbar(it.text(), long = true) }
    }

    private fun wanted() = mediaCall("GET", "monitored/wanted") { r ->
        r.onFailure(::fail)
        r.onSuccess { o ->
            content.removeAllViews(); serverBanner()
            if (!o.optBoolean("auto")) content.addView(design.banner(Tone.Warning, Icon.Alert, getString(R.string.series_wanted_auto_off), null, getString(R.string.nav_settings)) {
                startActivity(MediaSettingsActivity.intent(this, MediaSettingsActivity.QUALITY))
            }.view, design.lp(bottom = Space.MD))
            val items = o.objects("wanted")
            if (items.isEmpty()) { content.addView(design.state(Icon.Check, getString(R.string.series_wanted_empty), getString(R.string.series_wanted_empty_body)), design.lp(top = Space.LG)); return@onSuccess }
            content.addView(design.button(getString(R.string.series_wanted_all), ButtonKind.Tonal, Icon.Search) { search("monitored/search", JSONObject()) }, design.lp(bottom = Space.SM))
            val (movies, shows) = items.partition { it.optString("type") == "movie" }
            if (movies.isNotEmpty()) design.group(content, getString(R.string.discover_movies)).let { g -> for (m in movies) g.item(wantedRow(m, m.getString("name"))) }
            for ((name, list) in shows.groupBy { it.getString("name") }) design.group(content, name).let { g -> for (e in list) g.item(wantedRow(e, "${partOf(e)} · ${e.optString("title")}")) }
        }
    }

    private fun wantedRow(e: JSONObject, title: String): LinearLayout {
        val upgrade = e.optBoolean("upgrade")
        val detail = listOfNotNull(e.optLong("released").takeIf { it > 0 }?.let(::utcDay), if (upgrade) getString(R.string.series_wanted_upgrade) else lastText(e.text("last")),
            e.optInt("tries").takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.search_count, it, it) }).joinToString(" · ")
        val row = design.listRow(if (upgrade) Icon.Refresh else Icon.Search, title, detail, Trailing.None) { openTitle(e) }
        row.end.addView(design.button(getString(R.string.series_ep_search), ButtonKind.Text, compact = true) {
            val b = JSONObject().put("id", e.getString("id"))
            if (e.optString("type") == "movie") search("movies/search", b) else search("series/search", b.put("season", e.getInt("season")).put("episode", e.getInt("episode")))
        })
        return row.view
    }

    // --- history and blocklist ---------------------------------------------------------------------

    private fun history() = mediaCall("GET", "monitored/history") { r ->
        r.onFailure(::fail)
        r.onSuccess { o ->
            content.removeAllViews()
            val hist = o.objects("history"); val block = o.objects("blocklist")
            if (hist.isEmpty() && block.isEmpty()) { content.addView(design.state(Icon.Clock, getString(R.string.series_hist_empty), getString(R.string.series_hist_empty_body)), design.lp(top = Space.LG)); return@onSuccess }
            if (hist.isNotEmpty()) {
                val g = design.group(content)
                for (h in hist.take(150)) {
                    val detail = listOfNotNull(h.optString("quality").ifEmpty { null }, h.optString("release").ifEmpty { null }, h.text("reason")?.let { getString(MediaEngine.reasonText(it)) }, if (h.optBoolean("auto")) getString(R.string.series_hist_auto) else null).joinToString(" · ")
                    val (tone, text) = requestState(h.optString("state"))
                    val row = design.listRow(null, "${h.optString("name")}  ${partOf(h)}", detail, Trailing.None) { openTitle(h, h.optString("imdb")) }
                    row.end.addView(design.pill(getString(text), tone).view, design.lp(-2, -2, start = Space.SM))
                    g.item(row.view)
                }
            }
            if (block.isNotEmpty()) {
                val g = design.group(content, getString(R.string.series_blocklist), getString(R.string.series_blocklist_body))
                for (b in block) {
                    val row = design.listRow(Icon.Stop, b.optString("release").ifEmpty { b.optString("hash") }, "${b.optString("name")} · ${getString(MediaEngine.reasonText(b.optString("reason")))}", Trailing.None)
                    row.end.addView(design.button(getString(R.string.series_allow_again), ButtonKind.Text, compact = true) {
                        val api = if (b.optString("type") == "movie") "movies" else "series"
                        mediaCall("POST", "$api/blocklist/remove", body = JSONObject().put("hash", b.optString("hash")).put("id", b.optString("id"))) { res -> res.onSuccess { load() }.onFailure { e -> design.snackbar(e.text()) } }
                    })
                    g.item(row.view)
                }
            }
        }
    }

    // --- import -----------------------------------------------------------------------------------

    private fun api(type: String) = if (type == "movie") "movies" else "series"

    private fun importTab() = mediaCall("GET", "monitored/list") { r ->
        r.onFailure(::fail)
        r.onSuccess { o ->
            content.removeAllViews()
            val g = design.group(content)
            g.item(design.listRow(Icon.Folder, getString(R.string.series_import_library), getString(R.string.series_import_library_body)) { importLibrary("series") }.view)
            g.item(design.listRow(Icon.Video, getString(R.string.movie_import_library), getString(R.string.movie_import_library_body)) { importLibrary("movie") }.view)
            g.item(design.listRow(Icon.Layers, getString(R.string.series_import_catalog), getString(R.string.series_import_catalog_body)) { importCatalog() }.view)
            val lists = o.objects("lists")
            if (lists.isNotEmpty()) {
                val lg = design.group(content, getString(R.string.series_import_followed))
                for (l in lists) lg.item(design.listRow(Icon.Bookmark, l.optString("name"), getString(if (l.optString("type") == "movie") R.string.discover_movies else R.string.discover_shows), Trailing.None) {
                    design.confirm(getString(R.string.series_import_unfollow, l.optString("name")), getString(R.string.import_unfollow_body), getString(R.string.series_stop), destructive = true) {
                        mediaCall("POST", "${api(l.optString("type"))}/lists/remove", body = JSONObject().put("url", l.optString("url")).put("catalog", l.optString("catalog"))) { res -> res.onSuccess { load() }.onFailure { e -> design.snackbar(e.text()) } }
                    }
                }.view)
            }
        }
    }

    /** Which episodes to monitor is asked for shows only: a movie is one thing. */
    private fun askMode(type: String, title: String, go: (String) -> Unit) =
        if (type == "movie") go(SeriesCore.Monitor.ALL.key) else design.chooseMonitor(title, getString(R.string.series_import_mode), go)

    private fun importLibrary(type: String) {
        val s = design.sheet(getString(if (type == "movie") R.string.movie_import_library else R.string.series_import_library))
        s.body.addView(design.loading(getString(R.string.series_import_loading)))
        s.show()
        mediaCall("GET", "${api(type)}/import/library") { r ->
            s.body.removeAllViews()
            r.onFailure { s.body.addView(design.text(it.text(), TypeStyle.BodyMedium, p.error)); s.done() }
            r.onSuccess { o ->
                val items = o.objects("items")
                if (items.isEmpty()) { s.body.addView(design.state(Icon.Check, getString(R.string.series_import_none), getString(R.string.series_import_none_body))); s.done(); return@onSuccess }
                val g = design.group(s.body)
                for (m in items) g.item(design.listRow(null, m.optString("name") + m.optInt("year", 0).takeIf { it > 0 }?.let { " ($it)" }.orEmpty(), null, Trailing.None).view)
                s.actions(getString(R.string.import_n, items.size)) { askMode(type, getString(R.string.series_import_library)) { mode -> importItems(type, items, mode) }; true }
            }
        }
    }

    private fun importItems(type: String, items: List<JSONObject>, mode: String) =
        mediaCall("POST", "${api(type)}/import", body = JSONObject().put("items", JSONArray(items)).put("monitor", mode)) { r ->
            r.onSuccess { design.snackbar(getString(R.string.import_queued, it.optInt("queued")), long = true) }.onFailure { design.snackbar(it.text(), long = true) }
        }

    private fun importCatalog() {
        val s = design.sheet(getString(R.string.series_import_pick))
        s.body.addView(design.loading(getString(R.string.series_import_loading)))
        s.done(); s.show()
        mediaCall("GET", "discover/catalogs") { r ->
            s.body.removeAllViews()
            r.onFailure { s.body.addView(design.text(it.text(), TypeStyle.BodyMedium, p.error)) }
            r.onSuccess { o ->
                val all = o.objects("catalogs").filter { !it.optBoolean("genreRequired") }
                if (all.isEmpty()) { s.body.addView(design.text(getString(R.string.series_import_no_catalogs), TypeStyle.BodyMedium, p.onSurfaceVariant)); return@onSuccess }
                for ((type, title) in listOf("movie" to R.string.discover_movies, "series" to R.string.discover_shows)) {
                    val mine = all.filter { it.optString("type") == type }.ifEmpty { null } ?: continue
                    val g = design.group(s.body, getString(title))
                    for (c in mine) g.item(design.listRow(Icon.Layers, c.optString("name"), c.optString("addon"), Trailing.None) { s.close(); catalogActions(c) }.view)
                }
            }
        }
    }

    private fun catalogActions(c: JSONObject) {
        val limit = 25; val type = c.optString("type")
        val s = design.sheet(c.optString("name"), c.optString("addon"))
        val g = design.group(s.body)
        g.item(design.listRow(Icon.Plus, getString(R.string.import_once), getString(R.string.import_once_body, limit), Trailing.None) {
            s.close()
            askMode(type, c.optString("name")) { mode ->
                design.snackbar(getString(R.string.series_import_loading))
                mediaCall("GET", "discover/browse", mapOf("type" to type, "url" to c.optString("url"), "id" to c.optString("id"))) { r ->
                    r.onSuccess { o -> importItems(type, o.objects("results").take(limit).filter { it.optString("id").startsWith("tt") }, mode) }.onFailure { design.snackbar(it.text(), long = true) }
                }
            }
        }.view)
        g.item(design.listRow(Icon.Bookmark, getString(R.string.series_import_follow), getString(R.string.series_import_follow_body), Trailing.None) {
            s.close()
            askMode(type, c.optString("name")) { mode ->
                mediaCall("POST", "${api(type)}/lists/add", body = JSONObject().put("url", c.optString("url")).put("catalog", c.optString("id")).put("name", c.optString("name")).put("monitor", mode).put("limit", limit)) { r ->
                    r.onSuccess { design.snackbar(getString(R.string.series_import_following, c.optString("name"))); load() }.onFailure { design.snackbar(it.text(), long = true) }
                }
            }
        }.view)
        s.done(); s.show()
    }
}
