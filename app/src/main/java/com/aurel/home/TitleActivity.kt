package com.aurel.home

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * One movie or show: its details, what the library has of it (play, subtitles, delete), whether Aurel monitors
 * it, and downloading it, an episode or a season by hand. The parts load on their own, so a title in the
 * library works without internet.
 */
class TitleActivity : MobileActivity() {
    private val p get() = design.p
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var head: LinearLayout
    private lateinit var parts: LinearLayout
    private lateinit var type: String
    private lateinit var id: String
    private var name = ""
    private var year = 0
    private var poster = ""
    private var season = -1
    private val series get() = type == "series"
    /** The details from the addons; null while they load or when none could be read. */
    private var meta: JSONObject? = null
    private var metaError: String? = null
    /** The tracker's answer for this title: null while loading, tracked=false when it isn't monitored. */
    private var tracked: JSONObject? = null
    /** What the library has of it. */
    private var owned: JSONObject? = null
    private var laterButton: UiButton? = null

    private val known get() = OrganizerCore.IMDB.matches(id)
    private val isTracked get() = tracked?.optBoolean("tracked") == true
    private val present get() = owned?.optBoolean("present") == true
    private val api get() = if (series) "series" else "movies"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        type = intent.getStringExtra("type").orEmpty(); id = intent.getStringExtra("id").orEmpty()
        name = intent.getStringExtra("name").orEmpty(); year = intent.getIntExtra("year", 0); poster = intent.getStringExtra("poster").orEmpty().ifEmpty { if (known) LibraryIndex.poster(id) else "" }
        season = savedInstanceState?.getInt("season", -1) ?: -1
        val page = design.page(null, name, back = true)
        head = design.column(); page.addView(head)
        parts = design.column(); page.addView(parts)
        drawHead()
        loadMeta()
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putInt("season", season) }
    override fun onResumeUnlocked() = refresh()
    override fun onDestroy() { ui.removeCallbacksAndMessages(null); super.onDestroy() }

    private fun loadMeta() = mediaCall("GET", "discover/meta", mapOf("type" to type, "id" to id)) { r ->
        r.onFailure { metaError = it.text() }
        r.onSuccess {
            meta = it; metaError = null
            year = it.optInt("year", year); name = it.optString("name", name).ifEmpty { name }; poster = it.optString("poster").ifEmpty { poster }
        }
        drawHead(); drawParts()
    }

    /** Reads again what is in the library and what the tracker says. */
    private fun refresh() {
        mediaCall("GET", "library/item", mapOf("type" to type, "id" to id, "name" to name, "year" to year.toString())) { r ->
            owned = r.getOrNull() ?: JSONObject()
            if (!known) { tracked = JSONObject(); return@mediaCall drawParts() }
            mediaCall("GET", "$api/item", mapOf("id" to id)) { t -> tracked = t.getOrNull() ?: JSONObject(); drawParts() }
        }
    }

    // --- details ----------------------------------------------------------------------------------

    private fun JSONObject.words(key: String) = optString(key).takeIf { it.isNotEmpty() && it != "null" }

    private fun drawHead() {
        val m = meta ?: JSONObject()
        head.removeAllViews()
        m.optString("background").takeIf { it.startsWith("http") }?.let { bg ->
            head.addView(design.poster(bg, 1, 1), design.lp(h = design.dp(180), bottom = Space.MD))
        }
        val top = design.row().apply { gravity = android.view.Gravity.TOP }
        top.addView(design.poster(poster.ifEmpty { null }, 110, 165), design.lp(design.dp(110), design.dp(165), end = Space.LG))
        val words = design.column()
        words.addView(design.text(name, TypeStyle.TitleLarge))
        val line = listOfNotNull(getString(if (series) R.string.discover_show else R.string.discover_movie), year.takeIf { it > 0 }?.toString(), m.words("runtime")?.let { r -> Regex("(\\d+) ?min\\w*\\.?").matchEntire(r)?.let { getString(R.string.title_minutes, it.groupValues[1]) } ?: r }) + m.strings("genres").take(3)
        words.addView(design.text(line.joinToString(" · "), TypeStyle.BodyMedium, p.onSurfaceVariant), design.lp(top = Space.XS))
        m.words("rating")?.let { words.addView(design.text("★ $it", TypeStyle.TitleSmall, p.primary), design.lp(top = Space.XS)) }
        m.words("released")?.let { words.addView(design.text(getString(R.string.title_released, SeriesCore.parseReleased(it)?.let { d -> utcDay(d) } ?: it), TypeStyle.BodySmall, p.onSurfaceVariant), design.lp(top = Space.XS)) }
        top.addView(words, design.lp(0, -2, 1f))
        head.addView(top)
        m.words("description")?.let { head.addView(design.text(it, TypeStyle.BodyMedium, p.onSurfaceVariant), design.lp(top = Space.LG)) }
        val people = listOf(R.string.title_directors to m.strings("directors").take(4).joinToString(", "), R.string.title_cast to m.strings("cast").take(8).joinToString(", "), R.string.title_country to m.words("country").orEmpty())
        for ((label, value) in people) if (value.isNotEmpty()) {
            head.addView(design.text(getString(label), TypeStyle.TitleSmall), design.lp(top = Space.MD))
            head.addView(design.text(value, TypeStyle.BodyMedium, p.onSurfaceVariant))
        }
        if (!known) return
        val later = design.button(getString(if (Config(this).watchLater.any { it.id == id }) R.string.title_later_remove else R.string.title_later_add), ButtonKind.Outlined, Icon.Bookmark) { toggleLater() }
        laterButton = later
        val trailer = m.optString("trailer").takeIf { it.startsWith("https://") }
        val actions = design.row()
        actions.addView(later, design.lp(0, -2, 1f, end = if (trailer != null) Space.SM else 0))
        if (trailer != null) actions.addView(design.button(getString(R.string.title_trailer), ButtonKind.Outlined, Icon.Play) {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(trailer))) }
        }, design.lp(0, -2, 1f))
        head.addView(actions, design.lp(top = Space.LG))
    }

    private fun toggleLater() {
        val cfg = Config(this)
        val now = DiscoverCore.toggle(cfg.watchLater, StremioCore.MetaPreview(id, type, name, year.takeIf { it > 0 }, poster.takeIf { it.startsWith("http") }, null))
        cfg.watchLater = now
        val on = now.any { it.id == id }
        laterButton?.text = getString(if (on) R.string.title_later_remove else R.string.title_later_add)
        design.snackbar(getString(if (on) R.string.title_later_added else R.string.title_later_removed))
    }

    // --- the rest of the page ----------------------------------------------------------------------

    private fun drawParts() {
        parts.removeAllViews()
        val t = tracked
        if (t == null || owned == null) { parts.addView(design.loading(getString(R.string.title_loading)), design.lp(top = Space.LG)); return }
        if (meta == null && metaError != null) parts.addView(design.banner(Tone.Warning, Icon.Info, getString(R.string.title_no_details), metaError, getString(R.string.common_try_again)) {
            metaError = null; drawParts(); loadMeta()
        }.view, design.lp(top = Space.LG))
        if (series) drawSeries(t) else drawMovie(t)
        if (present) drawLibrary()
    }

    private fun drawMovie(t: JSONObject) {
        val file = owned!!.objects("files").firstOrNull()
        if (file != null) parts.addView(design.button(getString(R.string.title_play), ButtonKind.Filled, Icon.Play, large = true) { play(file) }, design.lp(top = Space.LG))
        if (!known) return
        if (file == null) parts.addView(design.button(getString(R.string.title_download_best), ButtonKind.Filled, Icon.Plus, large = true) { best(null, null, false) }, design.lp(top = Space.LG))
        val row = design.row()
        row.addView(design.button(getString(R.string.title_choose_stream), ButtonKind.Tonal, Icon.Tune) { pick(null, null, false) }, design.lp(0, -2, 1f))
        if (!isTracked) row.addView(design.button(getString(R.string.movie_monitor), ButtonKind.Tonal, Icon.Search) { addMonitored(null) }, design.lp(0, -2, 1f, start = Space.SM))
        parts.addView(row, design.lp(top = Space.SM))
        if (!isTracked) {
            if (file == null) parts.addView(design.text(getString(R.string.movie_monitor_body), TypeStyle.BodySmall, p.onSurfaceVariant), design.lp(top = Space.SM))
            return
        }
        val st = t.optString("status")
        val detail = when (st) {
            "wanted" -> listOfNotNull(lastText(t.text("last")), t.optInt("tries").takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.search_count, it, it) }).joinToString(" · ")
            "unaired" -> t.optLong("released").takeIf { it > 0 }?.let { getString(R.string.title_released, utcDay(it)) }
            else -> null
        }
        val g = monitorGroup(t, null)
        g.item(design.listRow(statusIcon(st) ?: Icon.Bookmark, statusText(st, movie = true), detail, Trailing.None).view)
        if (st != "have" && st != "downloading") g.item(design.listRow(Icon.Search, getString(R.string.series_ep_search), getString(R.string.movie_search_body), Trailing.None) { searchNow(null, null) }.view)
        monitorEnd(g, t)
    }

    /** The monitoring card, the season picker and the episodes of the chosen season. */
    private fun drawSeries(t: JSONObject) {
        if (known && !isTracked) parts.addView(design.button(getString(R.string.series_monitor), ButtonKind.Filled, Icon.Bookmark, large = true) { askMode() }, design.lp(top = Space.LG))
        if (isTracked) {
            val c = t.optJSONObject("counts") ?: JSONObject()
            val summary = if (c.optInt("missing") > 0) getString(R.string.series_summary, c.optInt("have"), c.optInt("total"), c.optInt("missing")) else getString(R.string.series_summary_all, c.optInt("have"), c.optInt("total"))
            val next = c.optLong("next").takeIf { it > 0 }?.let { getString(R.string.series_next_air, utcDay(it)) }
            val g = monitorGroup(t, listOfNotNull(summary, next).joinToString("\n"))
            g.item(design.listRow(Icon.Search, getString(R.string.series_search_missing), getString(R.string.series_search_missing_body), Trailing.None) { searchNow(null, null) }.view)
            monitorEnd(g, t)
        }
        val files = owned!!.objects("files").flatMap { f -> f.strings("keys").map { it to f } }.toMap()
        // Without the addons' list, the episodes are the ones in the library.
        val videos = meta?.objects("videos") ?: files.keys.map { k -> JSONObject().put("season", k.substringBefore(':').toIntOrNull() ?: 0).put("episode", k.substringAfter(':').toIntOrNull() ?: 0) }
        val seasons = videos.map { it.optInt("season") }.distinct().sorted().let { all -> all.filter { it > 0 } + all.filter { it == 0 } }
        if (seasons.isEmpty()) return
        if (season !in seasons) season = seasons.first()
        if (seasons.size > 1) parts.addView(design.listRow(Icon.Calendar, getString(R.string.title_pick_season), null, value = seasonName(season)) {
            design.choose(getString(R.string.title_pick_season), seasons.map { seasonName(it) to null }, seasons.indexOf(season)) { i -> season = seasons[i]; drawParts() }
        }.view.also { it.background = design.ripple(design.shape(design.containerColor, Shape.LG), design.shape(android.graphics.Color.WHITE, Shape.LG)) }, design.lp(top = Space.LG))
        drawSeason(videos.filter { it.optInt("season") == season }.sortedBy { it.optInt("episode") }, files)
    }

    private fun seasonName(n: Int) = if (n == 0) getString(R.string.title_specials) else getString(R.string.title_season, n)

    private fun drawSeason(eps: List<JSONObject>, files: Map<String, JSONObject>) {
        val states = tracked!!.objects("episodes").associateBy { "${it.optInt("season")}:${it.optInt("episode")}" }
        val group = design.group(parts, seasonName(season))
        if (known) group.item(design.listRow(Icon.Layers, getString(R.string.title_season_pack), getString(R.string.title_season_pack_body)) { choice(season, null, true) }.view)
        if (isTracked && eps.isNotEmpty()) {
            val all = eps.all { states["$season:${it.optInt("episode")}"]?.optBoolean("monitored") == true }
            group.item(design.switchRow(Icon.Bookmark, getString(R.string.series_season_monitor), null, all) { on -> post("series/monitor", body().put("season", season).put("on", on)) }.row.view)
            group.item(design.listRow(Icon.Search, getString(R.string.series_season_search), null, Trailing.None) { searchNow(season, null) }.view)
        }
        if (files.keys.any { it.startsWith("$season:") }) group.item(design.listRow(Icon.Trash, getString(R.string.title_season_delete), null, Trailing.None) { delete(season, null) }.view)
        val list = design.group(parts)
        (list.layoutParams as LinearLayout.LayoutParams).topMargin = design.dp(Space.SM)
        for (e in eps) {
            val n = e.optInt("episode"); val state = states["$season:$n"]; val file = files["$season:$n"]
            val st = state?.optString("status") ?: if (file != null) "have" else null
            val title = e.words("title") ?: file?.optString("name") ?: getString(R.string.title_episode, n)
            val why = if (st == "wanted") state?.text("last")?.let(::lastText) else null
            val detail = listOfNotNull(e.words("released")?.let { SeriesCore.parseReleased(it) }?.let(::utcDay), why, file?.optString("quality")?.ifEmpty { null }).joinToString(" · ")
            val row = design.listRow(statusIcon(st), "$n · $title", detail.ifEmpty { null }, Trailing.None, value = if (isTracked && st != null && file == null) statusText(st) else null) { episodeSheet(season, n, st, state?.optBoolean("monitored") == true, file) }
            if (file != null) row.end.addView(design.iconButton(Icon.Play, getString(R.string.title_play_episode, n)) { play(file, "$name ${episodeCode(season, n)}") })
            list.item(row.view)
        }
        if (eps.isEmpty()) list.item(design.listRow(null, getString(R.string.title_no_episodes), null, Trailing.None).view)
    }

    // --- monitoring -------------------------------------------------------------------------------

    private fun body() = JSONObject().put("id", id)

    private fun monitorGroup(t: JSONObject, summary: String?): MobileUi.GroupLayout {
        val g = design.group(parts, getString(R.string.series_monitoring), summary)
        g.item(design.switchRow(Icon.Bookmark, getString(R.string.series_monitored), null, t.optBoolean("monitored")) { on -> post("$api/set", body().put("monitored", on)) }.row.view)
        return g
    }

    private fun monitorEnd(g: MobileUi.GroupLayout, t: JSONObject) {
        val o = t.optJSONObject("override") ?: JSONObject()
        val custom = listOf("maxResolution", "cutoff", "upgrade").any { o.optInt(it, -1) >= 0 }
        g.item(design.listRow(Icon.Tune, getString(R.string.series_quality), null, value = getString(if (custom) R.string.series_quality_own else R.string.series_quality_follow)) { qualitySheet(t) }.view)
        g.item(design.listRow(Icon.Close, getString(R.string.series_stop), null, Trailing.None) {
            design.confirm(getString(R.string.series_stop_title, name), getString(R.string.series_stop_body), getString(R.string.series_stop), destructive = true) {
                mediaCall("POST", "$api/remove", body = body()) { r -> r.onSuccess { refresh() }.onFailure { design.snackbar(it.text()) } }
            }
        }.view)
    }

    private fun post(path: String, body: JSONObject) = mediaCall("POST", path, body = body) { r ->
        r.onSuccess { if (it.has("tracked")) { tracked = it; drawParts() } else refresh() }.onFailure { design.snackbar(it.text(), long = true) }
    }

    private fun searchNow(season: Int?, episode: Int?) {
        val b = body()
        season?.let { b.put("season", it) }; episode?.let { b.put("episode", it) }
        mediaCall("POST", "$api/search", body = b) { r ->
            r.onSuccess {
                val n = it.optInt("queued")
                design.snackbar(if (n == 0) getString(R.string.series_nothing_missing) else if (MediaHost.instance == null) getString(R.string.series_server_off) else resources.getQuantityString(R.plurals.searching_for, n, n), long = true)
                ui.postDelayed({ refresh() }, 4000)
            }.onFailure { design.snackbar(it.text(), long = true) }
        }
    }

    /** Asked every time a show is added: what should be monitored. */
    private fun askMode() = design.chooseMonitor(getString(R.string.series_monitor_title, name)) { addMonitored(it) }

    private fun addMonitored(mode: String?) =
        mediaCall("POST", "$api/add", body = body().put("name", name).put("year", year).put("poster", poster).put("monitor", mode ?: "all")) { r ->
            r.onSuccess {
                tracked = it; drawParts()
                design.snackbar(if (MediaHost.instance == null) getString(R.string.series_server_off) else getString(R.string.series_now_monitoring, name), long = true)
            }.onFailure { design.snackbar(it.text(), long = true) }
        }

    private fun qualitySheet(t: JSONObject) {
        val o = t.optJSONObject("override") ?: JSONObject()
        fun resName(v: Int) = when (v) { -1 -> getString(R.string.series_follow); 2160 -> "4K"; 0 -> getString(R.string.series_never); else -> "${v}p" }
        val s = design.sheet(getString(R.string.series_quality), name)
        val g = design.group(s.body)
        fun row(icon: Icon, title: Int, field: String, options: List<Int>, label: (Int) -> String) {
            val at = options.indexOf(o.optInt(field, -1)).coerceAtLeast(0)
            g.item(design.listRow(icon, getString(title), null, value = label(options[at])) {
                design.choose(getString(title), options.map { label(it) to null }, at) { i -> s.close(); post("$api/set", body().put(field, options[i])) }
            }.view)
        }
        val res = listOf(-1, 2160, 1080, 720, 480)
        row(Icon.Video, R.string.series_quality_max, "maxResolution", res, ::resName)
        row(Icon.Refresh, R.string.series_quality_cutoff, "cutoff", res, ::resName)
        row(Icon.Layers, R.string.series_quality_upgrade, "upgrade", listOf(-1, 1, 0)) { getString(when (it) { 1 -> R.string.series_on; 0 -> R.string.series_off; else -> R.string.series_follow }) }
        s.done(); s.show()
    }

    // --- the library ------------------------------------------------------------------------------

    private fun play(file: JSONObject, title: String = name) =
        runCatching { VideoProvider.play(this, File(file.getString("path")), title) }.onFailure { design.snackbar(it.text(), long = true) }

    private fun drawLibrary() {
        val o = owned!!; val files = o.objects("files")
        val first = files.firstOrNull()
        val subs = files.flatMap { it.strings("subs") }.distinct()
        val detail = listOfNotNull(sizeText(o.optLong("size")), if (series) resources.getQuantityString(R.plurals.file_count, files.size, files.size) else first?.optString("quality")?.ifEmpty { null },
            subs.takeIf { it.isNotEmpty() }?.let { getString(R.string.title_subs, it.joinToString(", ")) }).joinToString(" · ")
        val g = design.group(parts, getString(R.string.title_in_library), detail)
        g.item(design.listRow(Icon.Globe, getString(R.string.title_find_subs), null, Trailing.None) { subtitles(null, null) }.view)
        g.item(design.listRow(Icon.Edit, getString(R.string.title_fix), o.optString("folder")) { fixMatch() }.view)
        g.item(design.listRow(Icon.Trash, getString(R.string.title_delete), null, Trailing.None) { delete(null, null) }.view)
    }

    private fun subtitles(season: Int?, episode: Int?) {
        design.snackbar(getString(R.string.title_subs_looking))
        mediaCall("POST", "library/subtitles", body = part(season, episode)) { r ->
            r.onSuccess {
                val lacking = it.optInt("lacking")
                design.snackbar(if (lacking == 0) getString(R.string.title_subs_done) else getString(R.string.title_subs_missing, lacking, it.optInt("videos")), long = true); refresh()
            }.onFailure { design.snackbar(it.text(), long = true) }
        }
    }

    /** The library's own id: a folder without an IMDb id has one of its own. */
    private fun part(season: Int?, episode: Int?) = JSONObject().put("type", type).put("id", owned?.optString("id")?.ifEmpty { null } ?: id).apply {
        season?.let { put("season", it) }; episode?.let { put("episode", it) }
    }

    private fun delete(season: Int?, episode: Int?) {
        val what = when { season == null -> name; episode == null -> "$name · ${seasonName(season)}"; else -> "$name ${episodeCode(season, episode)}" }
        design.confirm(getString(R.string.title_delete_ask, what), getString(if (isTracked) R.string.title_delete_body_monitored else R.string.title_delete_body), getString(R.string.title_delete), destructive = true) {
            mediaCall("POST", "library/delete", body = part(season, episode)) { r ->
                r.onSuccess { design.snackbar(getString(R.string.title_deleted, sizeText(it.optLong("freed")))); if (!known && season == null) finish() else refresh() }.onFailure { design.snackbar(it.text(), long = true); refresh() }
            }
        }
    }

    private fun fixMatch() = design.pickTitle(type, name) { m ->
        design.confirm(getString(R.string.title_fix_ask, m.name + m.year?.let { " ($it)" }.orEmpty()), getString(R.string.title_fix_body), getString(R.string.title_fix_do)) {
            val to = JSONObject().put("type", type).put("name", m.name).put("year", m.year ?: 0).put("imdb", m.id)
            mediaCall("POST", "library/rematch", body = part(null, null).put("to", to)) { r ->
                r.onSuccess { finish(); openTitle(type, m.id, m.name, m.year ?: 0, m.poster.orEmpty()) }.onFailure { design.snackbar(it.text(), long = true) }
            }
        }
    }

    // --- downloading by hand ------------------------------------------------------------------------

    /** What to do with one episode: play it, download it now, or let the tracker handle it. */
    private fun episodeSheet(season: Int, episode: Int, st: String?, monitored: Boolean, file: JSONObject?) {
        val options = mutableListOf<Pair<String, String?>>(); val actions = mutableListOf<() -> Unit>()
        fun add(label: Int, detail: Int? = null, action: () -> Unit) { options += getString(label) to detail?.let(::getString); actions += action }
        if (file != null) add(R.string.title_play) { play(file, "$name ${episodeCode(season, episode)}") }
        if (known) {
            if (isTracked && (st == "wanted" || st == "unmonitored" || st == "upgradable")) add(R.string.series_ep_search) { searchNow(season, episode) }
            if (file == null) add(R.string.title_download_best, R.string.title_best_body) { best(season, episode, false) }
            add(R.string.title_choose_stream) { pick(season, episode, false) }
        }
        if (isTracked) add(if (monitored) R.string.series_ep_unmonitor else R.string.series_ep_monitor) { post("series/monitor", body().put("season", season).put("episode", episode).put("on", !monitored)) }
        if (file != null) { add(R.string.title_find_subs) { subtitles(season, episode) }; add(R.string.title_delete) { delete(season, episode) } }
        if (options.isNotEmpty()) design.choose(getString(R.string.title_episode_for, season, episode), options, -1, file?.let { "${it.optString("name")} · ${sizeText(it.optLong("size"))}" }) { i -> actions[i]() }
    }

    private fun choice(season: Int, episode: Int?, pack: Boolean) =
        design.choose(getString(R.string.title_season_pack_for, season), listOf(getString(R.string.title_download_best) to getString(R.string.title_best_body), getString(R.string.title_choose_stream) to null), -1) { i ->
            if (i == 0) best(season, episode, pack) else pick(season, episode, pack)
        }

    private fun request(season: Int?, episode: Int?, pack: Boolean) = JSONObject().put("type", type).put("id", id).put("name", name)
        .put("year", year).put("poster", poster).put("pack", pack).apply {
            if (season != null) put("season", season)
            if (episode != null) put("episode", episode)
        }

    private fun added(release: String) {
        design.snackbar(getString(R.string.title_added, release), getString(R.string.nav_downloads)) { startActivity(Intent(this, DownloadsActivity::class.java)) }
        refresh()
    }

    private fun best(season: Int?, episode: Int?, pack: Boolean) {
        design.snackbar(getString(R.string.title_looking), long = true)
        mediaCall("POST", "discover/quick", body = request(season, episode, pack)) { r ->
            r.onSuccess { added(it.optString("release")) }.onFailure { design.snackbar(it.text(), getString(R.string.title_choose_stream), long = true) { pick(season, episode, pack) } }
        }
    }

    private fun pick(season: Int?, episode: Int?, pack: Boolean) {
        val s = design.sheet(getString(R.string.title_streams))
        s.body.addView(design.loading(getString(R.string.title_looking)))
        s.done(); s.show()
        val q = mutableMapOf("type" to type, "id" to id)
        season?.let { q["season"] = it.toString() }
        episode?.let { q["episode"] = it.toString() }
        if (pack) q["packs"] = "1"
        mediaCall("GET", "discover/streams", q) { r ->
            s.body.removeAllViews()
            r.onFailure { s.body.addView(design.text(it.text(), TypeStyle.BodyMedium, p.error)) }
            r.onSuccess { o -> drawStreams(s, o) { st ->
                s.close()
                mediaCall("POST", "discover/download", body = request(season, episode, pack).put("stream", st)) { res ->
                    res.onSuccess { added(it.optString("release")) }.onFailure { e -> design.snackbar(e.text(), long = true) }
                }
            } }
        }
    }

    private fun drawStreams(s: MobileUi.Sheet, o: JSONObject, take: (JSONObject) -> Unit) {
        val streams = o.objects("streams"); val failed = o.strings("failed")
        if (streams.isEmpty()) {
            val all = failed.isNotEmpty() && failed.size == o.optInt("addons")
            s.body.addView(design.text(getString(if (o.optInt("addons") == 0) R.string.title_no_addons else if (all) R.string.err_addons_offline else R.string.title_no_streams), TypeStyle.BodyMedium, p.onSurfaceVariant))
            if (all || failed.isEmpty()) return
        } else s.body.addView(design.text(getString(R.string.title_streams_from, streams.size, o.optInt("addons") - failed.size), TypeStyle.BodyMedium, p.onSurfaceVariant), design.lp(bottom = Space.SM))
        if (failed.isNotEmpty()) s.body.addView(design.text(getString(R.string.title_streams_failed, failed.joinToString(", ")), TypeStyle.BodySmall, p.error), design.lp(bottom = Space.SM))
        val bestAt = o.optInt("best", -1)
        fun row(i: Int): View {
            val st = streams[i]; val ok = st.optBoolean("downloadable")
            val title = st.optString("quality").ifEmpty { st.optString("name").lineSequence().first() }
            val detail = listOfNotNull(st.optLong("size", 0).takeIf { it > 0 }?.let(::sizeText), if (st.isNull("seeders")) null else getString(R.string.title_seeders, st.optInt("seeders")), st.optString("addon").ifEmpty { null },
                if (i == bestAt) getString(R.string.title_best) else null, if (!ok) getString(R.string.title_not_downloadable) else null).joinToString(" · ")
            return design.listRow(if (i == bestAt) Icon.Star else null, title, detail + "\n" + st.optString("release"), Trailing.None) {
                if (ok) take(st) else design.snackbar(getString(R.string.title_not_downloadable_body), long = true)
            }.view
        }
        // First what the settings allow; the rest can still be picked by hand.
        val (fits, others) = streams.indices.partition { streams[it].optBoolean("fits") }
        if (fits.isNotEmpty()) design.group(s.body).let { g -> fits.forEach { g.item(row(it)) } }
        if (others.isNotEmpty()) design.group(s.body, getString(R.string.title_streams_outside)).let { g -> others.forEach { g.item(row(it)) } }
    }
}
