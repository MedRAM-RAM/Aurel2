package com.aurel.home

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.DateFormat
import java.util.Date

/** Settings > Library and downloads: downloads from Discover, what waits for you, past organizer runs, the organizer's settings and the Stremio library addon. */
class OrganizerActivity : MobileActivity() {
    private lateinit var cfg: Config
    private val p get() = design.p
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var live: LinearLayout
    private lateinit var settings: LinearLayout
    private lateinit var addon: LinearLayout
    private var subtitle: TextView? = null
    private var signature = ""
    private var loading = false
    private val tick = object : Runnable { override fun run() { refresh(); ui.postDelayed(this, 5000) } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cfg = Config(this)
        val page = design.page(null, getString(R.string.org_title), " ", back = true)
        subtitle = page.findViewWithTag("subtitle")
        design.topAction(Icon.Logs, getString(R.string.lib_log)) { logSheet() }
        design.topAction(Icon.Search, getString(R.string.lib_preview)) { organize(dry = true) }
        design.topAction(Icon.Refresh, getString(R.string.lib_organize_now)) { organize(dry = false) }
        live = design.column(); page.addView(live)
        settings = design.column(); page.addView(settings)
        addon = design.column(); page.addView(addon)
        drawSettings(); drawAddon()
        if (savedInstanceState == null) design.enter(page)
    }

    // A folder picked before file access was granted, applied once it is.
    private var pendingFolder: Pair<MediaFolders.Kind, File>? = null
    private val folders by lazy { val p = Paths(this); MediaFolders(this, cfg, Apps(this, p), Alpine(this, p)) }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        if (requestCode == Storage.REQUEST_CODE) applyPendingFolder()
    }

    private fun applyPendingFolder() {
        val (k, dir) = pendingFolder ?: return
        if (!Storage.hasAccess(this)) return
        pendingFolder = null
        setFolder(k, dir)
    }

    override fun onResumeUnlocked() { applyPendingFolder(); drawSettings(); drawAddon(); ui.removeCallbacks(tick); ui.post(tick) }
    override fun onPause() { ui.removeCallbacks(tick); super.onPause() }
    override fun onDestroy() { ui.removeCallbacksAndMessages(null); super.onDestroy() }

    // --- live part ---------------------------------------------------------------------------

    private fun refresh() {
        if (loading) return
        if (MediaHost.instance == null) {
            signature = "off"
            live.removeAllViews()
            live.addView(design.state(Icon.Server, getString(R.string.lib_server_off), getString(R.string.lib_server_off_body), getString(R.string.home_start_server)) {
                ServerService.start(this); ui.postDelayed({ refresh() }, 1500)
            })
            return
        }
        loading = true
        mediaCall("GET", "library") { r ->
            loading = false
            r.onFailure { design.snackbar(it.text()) }
            r.onSuccess { o ->
                val sig = o.toString()
                if (sig != signature) { signature = sig; drawLive(o) }
            }
        }
    }

    private fun drawLive(o: JSONObject) {
        live.removeAllViews()
        val c = o.getJSONObject("counts")
        subtitle?.text = getString(R.string.lib_counts, c.optInt("movies"), c.optInt("shows"), sizeText(c.optLong("free")))
        val notes = mutableListOf<String>()
        if (!o.optBoolean("hasClient")) notes += getString(R.string.lib_no_client)
        if (!o.optBoolean("hasJellyfin")) notes += getString(R.string.lib_no_jellyfin)
        o.optJSONArray("clients")?.let { a -> for (i in 0 until a.length()) a.getJSONObject(i).let { if (!it.optBoolean("running")) notes += getString(R.string.lib_client_down, if (it.optString("id") == "aria2") "aria2" else "qBittorrent") } }
        o.getJSONObject("organizer").optString("lastError").takeIf { it.isNotEmpty() && it != "null" }?.let { notes += getString(R.string.lib_last_error, it) }
        for (n in notes) live.addView(design.banner(Tone.Warning, Icon.Alert, n).view, design.lp(bottom = Space.SM))

        val reqs = o.getJSONArray("requests")
        live.addView(design.header(getString(R.string.lib_downloads)))
        val group = design.group(live)
        if (reqs.length() == 0) group.item(design.listRow(Icon.Download, getString(R.string.lib_nothing), getString(R.string.lib_nothing_body), Trailing.None).view)
        for (i in 0 until reqs.length()) group.item(requestRow(reqs.getJSONObject(i)))

        val org = o.getJSONObject("organizer")
        val review = org.optJSONArray("review") ?: JSONArray()
        if (review.length() > 0) {
            val g = design.group(live, getString(R.string.lib_waiting))
            for (i in 0 until review.length()) g.item(reviewRow(review.getJSONObject(i)))
        }
        val runs = org.optJSONArray("runs") ?: JSONArray()
        val rg = design.group(live, getString(R.string.lib_runs))
        if (runs.length() == 0) rg.item(design.listRow(Icon.Clock, getString(if (org.optBoolean("running")) R.string.lib_organizing else R.string.lib_no_runs),
            if (org.optBoolean("running")) null else getString(R.string.lib_no_runs_body), Trailing.None).view)
        for (i in 0 until runs.length()) rg.item(runRow(runs.getJSONObject(i)))
    }

    private fun requestRow(q: JSONObject): LinearLayout {
        val v = design.row().apply {
            minimumHeight = design.dp(72)
            setPadding(design.dp(Space.MD), design.dp(Space.SM), design.dp(Space.MD), design.dp(Space.SM))
        }
        v.addView(design.poster(q.optString("poster").ifEmpty { null }, 40, 60), design.lp(design.dp(40), design.dp(60), end = Space.MD))
        val words = design.column()
        val label = if (q.optString("type") == "series") {
            if (q.optBoolean("pack")) (if (q.isNull("season")) getString(R.string.lib_whole_show) else getString(R.string.title_season, q.optInt("season")))
            else "S%02dE%02d".format(q.optInt("season"), q.optInt("episode"))
        } else q.optInt("year", 0).takeIf { it > 0 }?.toString().orEmpty()
        words.addView(design.text(q.optString("name") + if (label.isNotEmpty()) "  $label" else "", TypeStyle.BodyLarge).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        words.addView(design.text(listOf(q.optString("quality"), q.optString("release")).filter { it.isNotEmpty() }.joinToString(" · "), TypeStyle.BodySmall, p.onSurfaceVariant).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        val state = q.optString("state")
        if (state == "downloading") {
            val pct = (q.optDouble("progress", 0.0) * 100).toInt()
            words.addView(LinearProgress(this, p.alpha(p.primary, 0.2f), p.primary).apply { fraction = (pct / 100f) }, design.lp(top = Space.XS))
            val speed = q.optLong("speed").takeIf { it > 0 }?.let { " · ${sizeText(it)}/s" }.orEmpty()
            val eta = q.optLong("eta").takeIf { it in 1..8_640_000 }?.let { " · " + if (it < 60) getString(R.string.lib_eta_s, it) else if (it < 3600) getString(R.string.lib_eta_m, it / 60) else getString(R.string.lib_eta_h, it / 3600, it % 3600 / 60) }.orEmpty()
            val missing = if (q.optString("torrentState") == "missing") " · " + getString(R.string.lib_not_in_client) else ""
            words.addView(design.text("$pct%$speed$eta$missing", TypeStyle.BodySmall, p.onSurfaceVariant))
        }
        v.addView(words, design.lp(0, -2, 1f))
        val (tone, text) = when (state) {
            "downloading" -> Tone.Warning to R.string.lib_state_downloading
            "downloaded" -> Tone.Primary to R.string.lib_state_soon
            "partial" -> Tone.Warning to R.string.lib_state_partial
            "organized" -> Tone.Success to R.string.lib_state_done
            "failed" -> Tone.Error to R.string.lib_state_failed
            else -> Tone.Neutral to R.string.lib_state_removed
        }
        v.addView(design.pill(getString(text), tone).view, design.lp(-2, -2, start = Space.SM))
        if (state != "removed") v.addView(design.iconButton(Icon.Trash, getString(R.string.lib_remove_download, q.optString("name"))) { removeSheet(q) })
        return v
    }

    private fun removeSheet(q: JSONObject) {
        design.confirm(getString(R.string.lib_remove_title, q.optString("name")), getString(R.string.lib_remove_body), getString(R.string.common_remove),
            destructive = true, checks = listOf(getString(R.string.lib_remove_files))) { checks ->
            mediaCall("POST", "library/requests/${q.getString("id")}/remove", body = JSONObject().put("deleteFiles", checks[0])) { r ->
                r.onSuccess { signature = ""; refresh() }.onFailure { design.snackbar(it.text()) }
            }
        }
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
        val seasonRow = design.row()
        val seg = design.segmented(listOf(getString(R.string.discover_movie), getString(R.string.discover_show)), if (series) 1 else 0) { series = it == 1; seasonRow.visibility = if (series) android.view.View.VISIBLE else android.view.View.GONE }
        s.body.addView(seg.view, design.lp(top = Space.MD))
        val name = design.field(s.body, getString(R.string.lib_title), guess?.optString("name").orEmpty())
        val year = design.field(s.body, getString(R.string.lib_year), guess?.optInt("year", 0)?.takeIf { it > 0 }?.toString().orEmpty(), numeric = true)
        val imdb = design.field(s.body, getString(R.string.lib_imdb), guess?.optString("imdb").orEmpty().takeIf { it != "null" }.orEmpty(), hint = "tt0133093")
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
        val row = design.listRow(Icon.Clock, getString(R.string.lib_run_title, r.optInt("count"), DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(r.optLong("at")))), names, Trailing.None)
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

    // --- organizer settings (stored directly: they apply the next time the organizer runs) -------

    private fun drawSettings() {
        settings.removeAllViews()
        drawFolders()
        val g = design.group(settings, getString(R.string.lib_organizer))
        val methods = listOf("link", "move")
        g.item(design.listRow(Icon.Link, getString(R.string.lib_method), null, value = getString(if (cfg.organizeMethod == "move") R.string.lib_method_move else R.string.lib_method_link)) {
            design.choose(getString(R.string.lib_method), listOf(getString(R.string.lib_method_link) to getString(R.string.lib_method_link_body), getString(R.string.lib_method_move) to getString(R.string.lib_method_move_body)),
                methods.indexOf(cfg.organizeMethod)) { cfg.organizeMethod = methods[it]; drawSettings() }
        }.view)
        g.item(design.switchRow(Icon.Bell, getString(R.string.lib_notices), getString(R.string.lib_notices_body), cfg.mediaNotices) { cfg.mediaNotices = it }.row.view)
        g.item(design.switchRow(Icon.Refresh, getString(R.string.lib_auto), getString(R.string.lib_auto_body), cfg.organizeAuto) { cfg.organizeAuto = it }.row.view)
        g.item(design.switchRow(Icon.Search, getString(R.string.lib_lookup), getString(R.string.lib_lookup_body), cfg.organizeLookup) { cfg.organizeLookup = it }.row.view)
        g.item(design.listRow(Icon.Key, getString(R.string.lib_tmdb), getString(R.string.lib_tmdb_body),
            value = getString(if (cfg.tmdbKey.isBlank()) R.string.lib_off else R.string.lib_tmdb_on)) { tmdbSheet() }.view)
        g.item(design.switchRow(Icon.Network, getString(R.string.lib_trackers_auto), getString(R.string.lib_trackers_auto_body), cfg.trackersAuto) { cfg.trackersAuto = it }.row.view)
        g.item(design.switchRow(Icon.Trash, getString(R.string.lib_remove_finished), getString(R.string.lib_remove_finished_body), cfg.removeFinished) { cfg.removeFinished = it }.row.view)
        g.item(design.listRow(Icon.Globe, getString(R.string.lib_subtitles), getString(R.string.lib_subtitles_body), value = cfg.subtitleLangs.ifEmpty { getString(R.string.lib_off) }) { subtitleSheet() }.view)
        val resolutions = listOf(2160, 1080, 720, 480, 0)
        val names = listOf("4K", "1080p", "720p", "480p", getString(R.string.lib_no_limit))
        g.item(design.listRow(Icon.Video, getString(R.string.lib_quality), getString(R.string.lib_quality_body), value = names[resolutions.indexOf(cfg.streamMaxResolution).coerceAtLeast(1)]) {
            design.choose(getString(R.string.lib_quality), names.map { it to null }, resolutions.indexOf(cfg.streamMaxResolution)) { cfg.streamMaxResolution = resolutions[it]; drawSettings() }
        }.view)
        g.item(design.listRow(Icon.Storage, getString(R.string.lib_max_size), getString(R.string.lib_max_size_body), value = if (cfg.streamMaxSizeGb == 0) getString(R.string.lib_no_limit) else "${cfg.streamMaxSizeGb} GB") { sizeSheet() }.view)
        g.item(design.listRow(Icon.Sparkle, getString(R.string.lib_suggest), getString(R.string.lib_suggest_body), Trailing.None) { suggest() }.view)
        val clients = listOf("auto", "qbittorrent", "aria2")
        g.item(design.listRow(Icon.Download, getString(R.string.lib_client), null, value = listOf(getString(R.string.lib_client_auto), "qBittorrent", "aria2")[clients.indexOf(cfg.torrentClient).coerceAtLeast(0)]) {
            design.choose(getString(R.string.lib_client), listOf(getString(R.string.lib_client_auto), "qBittorrent", "aria2").map { it to null }, clients.indexOf(cfg.torrentClient)) { cfg.torrentClient = clients[it]; drawSettings() }
        }.view)
        drawSeriesSettings()
    }

    /** Monitored shows: the automatic search and what counts as a good enough release. */
    private fun drawSeriesSettings() {
        val g = design.group(settings, getString(R.string.series_set_title))
        g.item(design.switchRow(Icon.Search, getString(R.string.series_set_auto), getString(R.string.series_set_auto_body), cfg.seriesAuto) { cfg.seriesAuto = it }.row.view)
        g.item(design.switchRow(Icon.Refresh, getString(R.string.series_set_upgrade), getString(R.string.series_set_upgrade_body), cfg.seriesUpgrade) { cfg.seriesUpgrade = it }.row.view)
        val cutoffs = listOf(2160, 1080, 720, 480, 0)
        val names = listOf("4K", "1080p", "720p", "480p", getString(R.string.series_never))
        g.item(design.listRow(Icon.Video, getString(R.string.series_set_cutoff), getString(R.string.series_set_cutoff_body), value = names[cutoffs.indexOf(cfg.seriesCutoff).coerceAtLeast(1)]) {
            design.choose(getString(R.string.series_set_cutoff), names.map { it to null }, cutoffs.indexOf(cfg.seriesCutoff)) { cfg.seriesCutoff = cutoffs[it]; drawSettings() }
        }.view)
        g.item(design.switchRow(Icon.Layers, getString(R.string.series_set_packs), getString(R.string.series_set_packs_body), cfg.seriesPacks) { cfg.seriesPacks = it; drawSettings() }.row.view)
        if (cfg.seriesPacks) {
            val packSeeders = listOf(5, 10, 25, 50, 100)
            g.item(design.listRow(Icon.Network, getString(R.string.series_set_pack_seeders), getString(R.string.series_set_pack_seeders_body), value = cfg.seriesPackMinSeeders.toString()) {
                design.choose(getString(R.string.series_set_pack_seeders), packSeeders.map { it.toString() to null }, packSeeders.indexOf(cfg.seriesPackMinSeeders)) { cfg.seriesPackMinSeeders = packSeeders[it]; drawSettings() }
            }.view)
        }
        val seeders = listOf(1, 2, 5, 10, 25)
        g.item(design.listRow(Icon.Network, getString(R.string.series_set_seeders), getString(R.string.series_set_seeders_body), value = cfg.seriesMinSeeders.toString()) {
            design.choose(getString(R.string.series_set_seeders), seeders.map { it.toString() to null }, seeders.indexOf(cfg.seriesMinSeeders)) { cfg.seriesMinSeeders = seeders[it]; drawSettings() }
        }.view)
        val hours = listOf(2, 6, 12, 24, 48)
        g.item(design.listRow(Icon.Clock, getString(R.string.series_set_stall), getString(R.string.series_set_stall_body), value = getString(R.string.series_hours, cfg.seriesStallHours)) {
            design.choose(getString(R.string.series_set_stall), hours.map { getString(R.string.series_hours, it) to null }, hours.indexOf(cfg.seriesStallHours)) { cfg.seriesStallHours = hours[it]; drawSettings() }
        }.view)
    }

    /** Suggests a resolution and size limit from the screen and the free space, and applies them if the user agrees. */
    private fun suggest() {
        val m = resources.displayMetrics
        background({ MediaHost.dirs(this).downloadsShows.let { generateSequence(it) { f -> f.parentFile }.firstOrNull { f -> f.exists() }?.usableSpace ?: 0L } }) { r ->
            val s = QualityCore.suggest(minOf(m.widthPixels, m.heightPixels), r.getOrDefault(0L))
            val res = if (s.resolution >= 2160) "4K" else "${s.resolution}p"
            val limit = if (s.maxGb == 0) getString(R.string.lib_no_limit) else "${s.maxGb} GB"
            design.confirm(getString(R.string.lib_suggest), getString(R.string.lib_suggest_result, res, limit), getString(R.string.lib_suggest_apply)) {
                cfg.streamMaxResolution = s.resolution; cfg.streamMaxSizeGb = s.maxGb; drawSettings()
            }
        }
    }

    private fun folderTitle(k: MediaFolders.Kind) = getString(when (k) {
        MediaFolders.Kind.DL_MOVIES -> R.string.lib_folder_dl_movies; MediaFolders.Kind.DL_SHOWS -> R.string.lib_folder_dl_shows
        MediaFolders.Kind.MOVIES -> R.string.lib_folder_movies; MediaFolders.Kind.SHOWS -> R.string.lib_folder_shows
    })

    private fun drawFolders() {
        val g = design.group(settings, getString(R.string.lib_folders), getString(R.string.lib_folders_body))
        for (k in MediaFolders.Kind.values()) {
            val icon = if (k == MediaFolders.Kind.DL_MOVIES || k == MediaFolders.Kind.DL_SHOWS) Icon.Download else Icon.Folder
            g.item(design.listRow(icon, folderTitle(k), folders.current(k).path) { chooseFolder(k) }.view)
        }
    }

    private fun chooseFolder(k: MediaFolders.Kind) {
        val volumes = Storage.volumes(this)
        val def = folders.default(k)
        val dirs = listOf(def) + volumes.map { v -> if (v.appDirOnly) File(v.appDir, "${MediaFoldersCore.BASE}/${k.sub}") else MediaFoldersCore.onVolume(v.root, k.sub) }
        val options = listOf(getString(R.string.lib_folder_default) to def.path) + volumes.mapIndexed { i, v ->
            v.label to dirs[i + 1].path + " · " + sizeText(v.free) + if (v.appDirOnly) " · " + getString(R.string.lib_folder_app_only) else ""
        }
        val current = folders.current(k).path
        design.choose(folderTitle(k), options, dirs.indexOfFirst { it.path == current }, getString(R.string.lib_folder_note)) { i ->
            val dir = dirs[i]
            val needs = getExternalFilesDirs(null).filterNotNull().none { dir.path.startsWith(it.path) }
            if (!needs || Storage.hasAccess(this)) setFolder(k, if (i == 0) null else dir)
            else { pendingFolder = k to dir; design.snackbar(getString(R.string.lib_folder_access, dir.path), long = true); Storage.requestAccess(this) }
        }
    }

    /** [dir] null: back to the default. */
    private fun setFolder(k: MediaFolders.Kind, dir: File?) {
        val target = dir ?: folders.default(k)
        if (!target.isDirectory && !target.mkdirs()) { design.snackbar(getString(R.string.lib_folder_cant, target.path), long = true); return }
        val before = cfg.mediaFolder(k.key)
        cfg.setMediaFolder(k.key, dir?.path)
        if (folders.dirs().conflict() != null) {
            cfg.setMediaFolder(k.key, before)
            design.snackbar(getString(R.string.lib_folder_clash), long = true); return
        }
        if (ServerService.running) ServerService.restart(this)
        design.snackbar(getString(R.string.lib_folder_set, target.path), long = true)
        drawSettings()
    }

    private fun tmdbSheet() {
        val s = design.sheet(getString(R.string.lib_tmdb), getString(R.string.lib_tmdb_sheet))
        val f = design.field(s.body, getString(R.string.lib_tmdb_key), cfg.tmdbKey, secret = true, mono = true)
        s.actions(getString(R.string.common_save)) {
            val key = f.value.trim()
            cfg.tmdbKey = key
            drawSettings()
            if (key.isNotEmpty()) background({ Tmdb.test(key) }) { r ->
                r.onSuccess { design.snackbar(getString(R.string.lib_tmdb_works, it)) }
                r.onFailure { design.snackbar(getString(R.string.lib_tmdb_failed, it.message ?: it.javaClass.simpleName), long = true) }
            }
            true
        }
        s.show()
    }

    private fun subtitleSheet() {
        val s = design.sheet(getString(R.string.lib_subtitles), getString(R.string.lib_subtitles_sheet))
        val f = design.field(s.body, getString(R.string.lib_languages), cfg.subtitleLangs.replace(",", ", "), hint = "ara, eng")
        s.actions(getString(R.string.common_save)) {
            val raw = f.value.split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() }
            val codes = raw.map { OrganizerCore.languageCode(it) ?: run { f.error(getString(R.string.lib_unknown_language, it)); return@actions false } }.distinct()
            cfg.subtitleLangs = codes.joinToString(","); drawSettings(); true
        }
        s.show()
    }

    private fun sizeSheet() {
        val s = design.sheet(getString(R.string.lib_max_size), getString(R.string.lib_max_size_sheet))
        val f = design.field(s.body, getString(R.string.lib_gb), cfg.streamMaxSizeGb.toString(), numeric = true)
        s.actions(getString(R.string.common_save)) {
            val v = f.value.trim().toIntOrNull()
            if (v == null || v !in 0..500) { f.error(getString(R.string.lib_size_error)); return@actions false }
            cfg.streamMaxSizeGb = v; drawSettings(); true
        }
        s.show()
    }

    // --- Stremio library addon --------------------------------------------------------------

    private fun drawAddon() {
        addon.removeAllViews()
        val g = design.group(addon, getString(R.string.lib_stremio), getString(R.string.lib_stremio_body))
        g.item(design.switchRow(Icon.Play, getString(R.string.lib_stremio_on), null, cfg.libraryAddon) { on ->
            cfg.libraryAddon = on
            val host = MediaHost.instance
            if (host != null) { if (on) host.startLibraryAddon()?.let { design.snackbar(it) } else host.stopLibraryAddon() }
            drawAddon()
        }.row.view)
        if (!cfg.libraryAddon) return
        val ip = Device.localIps().firstOrNull()
        val url = ip?.let { "http://$it:${LibraryAddon.PORT}/${cfg.libraryAddonKey}/manifest.json" }
        g.item(design.listRow(Icon.Copy, getString(R.string.lib_stremio_copy), url?.let { getString(R.string.lib_stremio_copy_body) } ?: getString(R.string.home_connect_wifi), Trailing.None) {
            url?.let { design.copy(getString(R.string.lib_stremio_address), it, sensitive = true) }
        }.view)
        if (url != null) g.item(design.listRow(Icon.OpenExternal, getString(R.string.lib_stremio_open), null, Trailing.External) {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url.replaceFirst("http:", "stremio:")))) }.onFailure { design.snackbar(getString(R.string.lib_stremio_missing)) }
        }.view)
        g.item(design.listRow(Icon.Key, getString(R.string.lib_stremio_newkey), getString(R.string.lib_stremio_newkey_body), Trailing.None) {
            design.confirm(getString(R.string.lib_stremio_newkey), getString(R.string.lib_stremio_newkey_body), getString(R.string.lib_stremio_newkey_do)) {
                cfg.libraryAddonKey = cfg.randomKey(); drawAddon()
            }
        }.view)
    }
}
