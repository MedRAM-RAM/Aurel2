package com.aurel.home

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date

/** Imports: the files that wait for the user's decision, and what the organizer did (with undo). Its settings are in [MediaSettingsActivity]. */
class OrganizerActivity : MobileActivity() {
    private val p get() = design.p
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var live: LinearLayout
    private var subtitle: TextView? = null
    private var signature = ""
    private var loading = false
    private val tick = object : Runnable { override fun run() { refresh(); ui.postDelayed(this, 5000) } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = design.page(null, getString(R.string.org_title), " ", back = true)
        subtitle = page.findViewWithTag("subtitle")
        design.topAction(Icon.Logs, getString(R.string.lib_log)) { logSheet() }
        design.topAction(Icon.Search, getString(R.string.lib_preview)) { organize(dry = true) }
        design.topAction(Icon.Refresh, getString(R.string.lib_organize_now)) { organize(dry = false) }
        live = design.column(); page.addView(live)
        if (savedInstanceState == null) design.enter(page)
    }

    override fun onResumeUnlocked() { ui.removeCallbacks(tick); ui.post(tick) }
    override fun onPause() { ui.removeCallbacks(tick); super.onPause() }
    override fun onDestroy() { ui.removeCallbacksAndMessages(null); super.onDestroy() }

    private fun refresh() {
        if (loading) return
        loading = true
        mediaCall("GET", "library") { r ->
            loading = false
            r.onFailure { design.snackbar(it.text()) }
            r.onSuccess { o ->
                // The requests move all the time and are not shown here.
                o.remove("requests")
                val sig = o.toString() + (MediaHost.instance == null)
                if (sig != signature) { signature = sig; drawLive(o) }
            }
        }
    }

    private fun drawLive(o: JSONObject) {
        live.removeAllViews()
        val c = o.getJSONObject("counts")
        subtitle?.text = getString(R.string.lib_counts, c.optInt("movies"), c.optInt("shows"), sizeText(c.optLong("free")))
        if (MediaHost.instance == null) live.addView(design.banner(Tone.Warning, Icon.Server, getString(R.string.lib_server_off), getString(R.string.lib_server_off_body), getString(R.string.home_start_server)) {
            ServerService.start(this); ui.postDelayed({ refresh() }, 1500)
        }.view, design.lp(bottom = Space.SM))
        val notes = mutableListOf<String>()
        if (!o.optBoolean("hasClient")) notes += getString(R.string.lib_no_client)
        if (!o.optBoolean("hasJellyfin")) notes += getString(R.string.lib_no_jellyfin)
        for (client in o.objects("clients")) if (!client.optBoolean("running")) notes += getString(R.string.lib_client_down, if (client.optString("id") == "aria2") "aria2" else "qBittorrent")
        o.getJSONObject("organizer").optString("lastError").takeIf { it.isNotEmpty() && it != "null" }?.let { notes += getString(R.string.lib_last_error, it) }
        for (n in notes) live.addView(design.banner(Tone.Warning, Icon.Alert, n).view, design.lp(bottom = Space.SM))

        val org = o.getJSONObject("organizer")
        val review = org.optJSONArray("review") ?: JSONArray()
        val waiting = design.group(live, getString(R.string.lib_waiting))
        if (review.length() == 0) waiting.item(design.listRow(Icon.Check, getString(R.string.lib_waiting_none), getString(R.string.lib_waiting_none_body), Trailing.None).view)
        for (i in 0 until review.length()) waiting.item(reviewRow(review.getJSONObject(i)))
        val runs = org.optJSONArray("runs") ?: JSONArray()
        val rg = design.group(live, getString(R.string.lib_runs))
        if (runs.length() == 0) rg.item(design.listRow(Icon.Clock, getString(if (org.optBoolean("running")) R.string.lib_organizing else R.string.lib_no_runs),
            if (org.optBoolean("running")) null else getString(R.string.lib_no_runs_body), Trailing.None).view)
        for (i in 0 until runs.length()) rg.item(runRow(runs.getJSONObject(i)))
    }

    private fun reviewRow(e: JSONObject): LinearLayout {
        val guess = e.optJSONObject("guess")
        val why = e.optString("reason") + (guess?.let { " · " + getString(R.string.lib_looks_like, it.optString("name") + it.optInt("year", 0).takeIf { y -> y > 0 }?.let { y -> " ($y)" }.orEmpty()) }.orEmpty())
        val row = design.listRow(Icon.Info, e.optString("path").substringAfterLast('/'), why, Trailing.None) { fileSheet(e) }
        row.end.addView(design.button(getString(R.string.lib_ignore), ButtonKind.Text, compact = true) {
            mediaCall("POST", "library/review/${e.getString("id")}/ignore") { r -> r.onSuccess { signature = ""; refresh() }.onFailure { design.snackbar(it.text()) } }
        })
        return row.view
    }

    private fun fileSheet(e: JSONObject) {
        val guess = e.optJSONObject("guess")
        val s = design.sheet(getString(R.string.lib_file_it), e.optString("path"))
        var series = guess?.optString("type") == "series"
        var nameOf: () -> String = { "" }
        var fill: (StremioCore.MetaPreview) -> Unit = {}
        val seasonRow = design.row()
        val seg = design.segmented(listOf(getString(R.string.discover_movie), getString(R.string.discover_show)), if (series) 1 else 0) { series = it == 1; seasonRow.visibility = if (series) android.view.View.VISIBLE else android.view.View.GONE }
        s.body.addView(seg.view, design.lp(top = Space.MD))
        s.body.addView(design.button(getString(R.string.pick_title), ButtonKind.Tonal, Icon.Search) {
            design.pickTitle(if (series) "series" else "movie", nameOf()) { m -> fill(m) }
        }, design.lp(top = Space.MD))
        val name = design.field(s.body, getString(R.string.lib_title), guess?.optString("name").orEmpty())
        val year = design.field(s.body, getString(R.string.lib_year), guess?.optInt("year", 0)?.takeIf { it > 0 }?.toString().orEmpty(), numeric = true)
        val imdb = design.field(s.body, getString(R.string.lib_imdb), guess?.optString("imdb").orEmpty().takeIf { it != "null" }.orEmpty(), hint = "tt0133093")
        nameOf = { name.value }
        fill = { m -> name.edit.setText(m.name); year.edit.setText(m.year?.toString().orEmpty()); imdb.edit.setText(m.id) }
        val season = design.field(seasonRow, getString(R.string.title_season_label), guess?.optInt("season", -1)?.takeIf { it >= 0 }?.toString().orEmpty(), numeric = true)
        val episode = design.field(seasonRow, getString(R.string.lib_episode), guess?.optJSONArray("episodes")?.optInt(0, -1)?.takeIf { it >= 0 }?.toString().orEmpty(), numeric = true)
        season.view.layoutParams = design.lp(0, -2, 1f, top = Space.LG, end = Space.SM)
        episode.view.layoutParams = design.lp(0, -2, 1f, top = Space.LG)
        s.body.addView(seasonRow); seasonRow.visibility = if (series) android.view.View.VISIBLE else android.view.View.GONE
        var replace = false
        s.body.addView(design.switchRow(null, getString(R.string.lib_replace), getString(R.string.lib_replace_body), false) { replace = it }.row.view, design.lp(top = Space.MD))
        s.actions(getString(R.string.lib_file_it)) {
            name.error(null)
            if (name.value.isBlank()) { name.error(getString(R.string.lib_title_missing)); return@actions false }
            val body = JSONObject().put("type", if (series) "series" else "movie").put("name", name.value.trim()).put("year", year.value.toIntOrNull() ?: 0)
                .put("imdb", imdb.value.trim()).put("season", season.value.toIntOrNull() ?: -1).put("episode", episode.value.toIntOrNull() ?: -1).put("replace", replace)
            mediaCall("POST", "library/review/${e.getString("id")}", body = body) { r ->
                r.onSuccess { design.snackbar(getString(R.string.lib_filed, it.optString("destination"))); signature = ""; refresh() }.onFailure { design.snackbar(it.text(), long = true) }
            }
            true
        }
        s.show()
    }

    private fun runRow(r: JSONObject): LinearLayout {
        val items = r.optJSONArray("items") ?: JSONArray()
        val names = (0 until minOf(items.length(), 3)).joinToString(" · ") { items.getJSONObject(it).optString("dest").substringAfterLast('/') } + if (items.length() > 3) " …" else ""
        val row = design.listRow(Icon.Clock, getString(R.string.lib_run_title, r.optInt("count"), DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, resources.configuration.locales[0]).format(Date(r.optLong("at")))), names, Trailing.None)
        if (r.optBoolean("undone")) row.value.apply { text = getString(R.string.lib_undone); visibility = android.view.View.VISIBLE }
        else row.end.addView(design.button(getString(R.string.lib_undo), ButtonKind.Text, Icon.Undo, compact = true) {
            design.confirm(getString(R.string.lib_undo_title), getString(R.string.lib_undo_body), getString(R.string.lib_undo)) {
                mediaCall("POST", "library/undo", body = JSONObject().put("run", r.getString("id"))) { res ->
                    res.onSuccess { design.snackbar(getString(R.string.lib_undone_count, it.optInt("undone"))); signature = ""; refresh() }.onFailure { e -> design.snackbar(e.text()) }
                }
            }
        })
        return row.view
    }

    private fun organize(dry: Boolean) {
        if (!dry) {
            design.snackbar(getString(R.string.lib_organizing))
            mediaCall("POST", "library/organize", body = JSONObject().put("dryRun", false)) { r ->
                r.onSuccess { signature = ""; ui.postDelayed({ refresh() }, 2000) }.onFailure { design.snackbar(it.text()) }
            }
            return
        }
        val s = design.sheet(getString(R.string.lib_preview))
        s.body.addView(design.loading(getString(R.string.lib_checking)))
        s.done(); s.show()
        mediaCall("POST", "library/organize", body = JSONObject().put("dryRun", true)) { r ->
            s.body.removeAllViews()
            r.onFailure { s.body.addView(design.text(it.text(), TypeStyle.BodyMedium, p.error)) }
            r.onSuccess { o ->
                val plans = o.optJSONArray("plans") ?: JSONArray()
                if (plans.length() == 0) { s.body.addView(design.text(getString(R.string.lib_preview_none), TypeStyle.BodyLarge, p.onSurfaceVariant)); return@onSuccess }
                val g = design.group(s.body)
                for (i in 0 until minOf(plans.length(), 60)) {
                    val pl = plans.getJSONObject(i)
                    val dest = pl.optString("destination").takeIf { it.isNotEmpty() && it != "null" }
                    g.item(design.listRow(null, pl.optString("source").substringAfterLast('/'), if (dest != null) "→ $dest" else pl.optString("reason"), Trailing.None, value = pl.optString("action")).view)
                }
            }
        }
    }

    private fun logSheet() {
        val s = design.sheet(getString(R.string.lib_log))
        s.body.addView(design.loading(getString(R.string.lib_checking)))
        s.done(); s.show()
        mediaCall("GET", "library/log") { r ->
            s.body.removeAllViews()
            val lines = r.getOrNull()?.optJSONArray("lines")?.let { a -> (0 until a.length()).joinToString("\n") { a.getString(it) } }.orEmpty()
            val box = design.text(lines.ifEmpty { r.exceptionOrNull()?.text() ?: getString(R.string.home_no_activity) }, TypeStyle.BodySmall, p.onSurfaceVariant).apply {
                typeface = android.graphics.Typeface.MONOSPACE; textSize = 11.5f; setTextIsSelectable(true)
                background = design.shape(p.surfaceHighest, Shape.MD)
                setPadding(design.dp(Space.MD), design.dp(Space.MD), design.dp(Space.MD), design.dp(Space.MD))
            }
            s.body.addView(box)
        }
    }
}
