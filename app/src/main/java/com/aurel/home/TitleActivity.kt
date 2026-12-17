package com.aurel.home

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import org.json.JSONArray
import org.json.JSONObject

/** One movie or show: details, what the library already has, and downloading it (or an episode, or a season pack). */
class TitleActivity : MobileActivity() {
    private val p get() = design.p
    private lateinit var content: LinearLayout
    private lateinit var type: String
    private lateinit var id: String
    private var name = ""
    private var year = 0
    private var poster = ""
    private var season = 1
    private var meta: JSONObject? = null
    /** The tracker's answer for this show (series/item): null while loading, tracked=false when it isn't monitored. */
    private var tracked: JSONObject? = null
    private var inLibraryEpisodes: Set<String> = emptySet()
    private lateinit var seriesBox: LinearLayout
    private var laterButton: UiButton? = null

    private fun toggleLater() {
        val cfg = Config(this)
        val now = DiscoverCore.toggle(cfg.watchLater, StremioCore.MetaPreview(id, type, name, year.takeIf { it > 0 }, poster.takeIf { it.startsWith("http") }, null))
        cfg.watchLater = now
        val on = now.any { it.id == id }
        laterButton?.text = getString(if (on) R.string.title_later_remove else R.string.title_later_add)
        design.snackbar(getString(if (on) R.string.title_later_added else R.string.title_later_removed))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        type = intent.getStringExtra("type").orEmpty(); id = intent.getStringExtra("id").orEmpty()
        name = intent.getStringExtra("name").orEmpty(); year = intent.getIntExtra("year", 0); poster = intent.getStringExtra("poster").orEmpty()
        content = design.page(null, name, back = true)
        content.addView(design.loading(getString(R.string.title_loading)))
        mediaCall("GET", "discover/meta", mapOf("type" to type, "id" to id)) { r ->
            content.removeAllViews()
            r.onFailure { content.addView(design.state(Icon.Alert, getString(R.string.discover_failed), it.text(), tone = Tone.Error)) }
            r.onSuccess(::draw)
        }
    }

    private fun draw(meta: JSONObject) {
        val series = type == "series"
        meta.optString("background").takeIf { it.startsWith("http") }?.let { bg ->
            content.addView(design.poster(bg, 1, 1).apply { layoutParams = LinearLayout.LayoutParams(-1, design.dp(180)) }, design.lp(h = design.dp(180), bottom = Space.MD))
        }
        val head = design.row().apply { gravity = android.view.Gravity.TOP }
        head.addView(design.poster(meta.optString("poster").ifEmpty { poster }.ifEmpty { null }, 110, 165), design.lp(design.dp(110), design.dp(165), end = Space.LG))
        val words = design.column()
        val genres = meta.optJSONArray("genres")?.let { g -> (0 until minOf(g.length(), 3)).map { g.getString(it) } }.orEmpty()
        val line = listOfNotNull(getString(if (series) R.string.discover_show else R.string.discover_movie),
            meta.optInt("year", 0).takeIf { it > 0 }?.toString(), meta.optString("runtime").takeIf { it.isNotEmpty() && it != "null" }) + genres
        words.addView(design.text(meta.optString("name", name), TypeStyle.TitleLarge))
        words.addView(design.text(line.joinToString(" · "), TypeStyle.BodyMedium, p.onSurfaceVariant), design.lp(top = Space.XS))
        meta.optString("rating").takeIf { it.isNotEmpty() && it != "null" }?.let {
            words.addView(design.text("★ $it", TypeStyle.TitleSmall, p.primary), design.lp(top = Space.XS))
        }
        meta.optString("released").takeIf { it.isNotEmpty() && it != "null" }?.let {
            words.addView(design.text(getString(R.string.title_released, it), TypeStyle.BodySmall, p.onSurfaceVariant), design.lp(top = Space.XS))
        }
        val lib = meta.optJSONObject("library")
        if (lib?.optBoolean("present") == true) words.addView(design.pill(getString(R.string.title_in_library), Tone.Success).view, design.lp(-2, -2, top = Space.SM))
        head.addView(words, design.lp(0, -2, 1f))
        content.addView(head)
        meta.optString("description").takeIf { it.isNotEmpty() && it != "null" }?.let {
            content.addView(design.text(it, TypeStyle.BodyMedium, p.onSurfaceVariant), design.lp(top = Space.LG))
        }
        for ((label, key) in listOf(R.string.title_directors to "directors", R.string.title_cast to "cast")) {
            val names = meta.optJSONArray(key)?.let { a -> (0 until minOf(a.length(), 8)).map { a.getString(it) } }.orEmpty()
            if (names.isEmpty()) continue
            content.addView(design.text(getString(label), TypeStyle.TitleSmall), design.lp(top = Space.MD))
            content.addView(design.text(names.joinToString(", "), TypeStyle.BodyMedium, p.onSurfaceVariant))
        }
        meta.optString("country").takeIf { it.isNotEmpty() && it != "null" }?.let {
            content.addView(design.text(getString(R.string.title_country), TypeStyle.TitleSmall), design.lp(top = Space.MD))
            content.addView(design.text(it, TypeStyle.BodyMedium, p.onSurfaceVariant))
        }
        year = meta.optInt("year", year); name = meta.optString("name", name); poster = meta.optString("poster").ifEmpty { poster }
        val saved = Config(this).watchLater
        val later = design.button(getString(if (saved.any { it.id == id }) R.string.title_later_remove else R.string.title_later_add), ButtonKind.Outlined, Icon.Bookmark) { toggleLater() }
        laterButton = later
        val trailer = meta.optString("trailer").takeIf { it.startsWith("https://") }
        val actions = design.row()
        actions.addView(later, design.lp(0, -2, 1f, end = if (trailer != null) Space.SM else 0))
        if (trailer != null) actions.addView(design.button(getString(R.string.title_trailer), ButtonKind.Outlined, Icon.Play) {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(trailer))) }
        }, design.lp(0, -2, 1f))
        content.addView(actions, design.lp(top = Space.LG))
        if (!series) {
            content.addView(design.button(getString(R.string.title_download_best), ButtonKind.Filled, Icon.Plus, large = true) { best(null, null, false) }, design.lp(top = Space.LG))
            content.addView(design.button(getString(R.string.title_choose_stream), ButtonKind.Tonal, Icon.Tune) { pick(null, null, false) }, design.lp(top = Space.SM))
            return
        }
        this.meta = meta
        inLibraryEpisodes = lib?.optJSONArray("episodes")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }.orEmpty()
        seriesBox = design.column()
        content.addView(seriesBox)
        loadTracked()
    }

    private fun loadTracked() {
        if (!id.startsWith("tt")) { tracked = JSONObject().put("tracked", false); drawSeries(); return }
        mediaCall("GET", "series/item", mapOf("id" to id)) { r ->
            tracked = r.getOrNull() ?: JSONObject().put("tracked", false)
            drawSeries()
        }
    }

    private val isTracked get() = tracked?.optBoolean("tracked") == true

    /** The status of "season:episode" from the tracker, or "have" when the library has it and nothing tracks it. */
    private fun statusOf(season: Int, episode: Int): String? {
        val key = "$season:$episode"
        if (isTracked) tracked!!.optJSONArray("episodes")?.let { a ->
            for (i in 0 until a.length()) a.getJSONObject(i).let { if (it.optInt("season") == season && it.optInt("episode") == episode) return it.optString("status") }
        }
        return if (key in inLibraryEpisodes) "have" else null
    }

    private fun monitoredOf(season: Int, episode: Int): Boolean = tracked?.optJSONArray("episodes")?.let { a ->
        (0 until a.length()).map { a.getJSONObject(it) }.firstOrNull { it.optInt("season") == season && it.optInt("episode") == episode }?.optBoolean("monitored")
    } == true

    private fun statusText(st: String) = getString(when (st) {
        "have" -> R.string.series_st_have; "upgradable" -> R.string.series_st_upgrade; "downloading" -> R.string.series_st_downloading
        "wanted" -> R.string.series_st_wanted; "unaired" -> R.string.series_st_unaired; else -> R.string.series_st_unmonitored
    })

    private fun statusIcon(st: String?) = when (st) {
        "have" -> Icon.Check; "upgradable" -> Icon.Refresh; "downloading" -> Icon.Download; "wanted" -> Icon.Search; "unaired" -> Icon.Clock; else -> null
    }

    /** The monitoring card, the season picker and the episodes of the chosen season. */
    private fun drawSeries() {
        val meta = meta ?: return
        seriesBox.removeAllViews()
        if (id.startsWith("tt") && tracked != null) {
            if (!isTracked) seriesBox.addView(design.button(getString(R.string.series_monitor), ButtonKind.Tonal, Icon.Bookmark, large = true) { askMode() }, design.lp(top = Space.LG))
            else monitorGroup(tracked!!)
        }
        val seasons = meta.optJSONArray("seasons")?.let { a -> (0 until a.length()).map { a.getInt(it) } }.orEmpty().filter { it > 0 }.ifEmpty { listOf(1) }
        if (season !in seasons) season = seasons.first()
        val picker = design.column()
        seriesBox.addView(picker, design.lp(top = Space.LG))
        if (seasons.size > 1) picker.addView(design.listRow(Icon.Calendar, getString(R.string.title_pick_season), null, value = getString(R.string.title_season, season)) {
            design.choose(getString(R.string.title_pick_season), seasons.map { getString(R.string.title_season, it) to null }, seasons.indexOf(season)) { i -> season = seasons[i]; drawSeries() }
        }.view.also { it.background = design.shape(design.containerColor, Shape.LG); it.isClickable = true })
        drawSeason(meta)
    }

    private fun drawSeason(meta: JSONObject) {
        val videos = meta.optJSONArray("videos") ?: JSONArray()
        val box = design.column()
        seriesBox.addView(box)
        val group = design.group(box, getString(R.string.title_season, season))
        group.item(design.listRow(Icon.Layers, getString(R.string.title_season_pack), getString(R.string.title_season_pack_body)) { choice(season, null, true) }.view)
        val eps = (0 until videos.length()).map { videos.getJSONObject(it) }.filter { it.optInt("season") == season }.sortedBy { it.optInt("episode") }
        if (isTracked && eps.isNotEmpty()) {
            val all = eps.all { monitoredOf(season, it.optInt("episode")) }
            group.item(design.switchRow(Icon.Bookmark, getString(R.string.series_season_monitor), null, all) { on -> post("series/monitor", JSONObject().put("id", id).put("season", season).put("on", on)) }.row.view)
            group.item(design.listRow(Icon.Search, getString(R.string.series_season_search), null, Trailing.None) { searchNow(season, null) }.view)
        }
        val episodes = design.group(box)
        (episodes.layoutParams as LinearLayout.LayoutParams).topMargin = design.dp(Space.SM)
        for (e in eps) {
            val n = e.optInt("episode")
            val title = e.optString("title").takeIf { it.isNotEmpty() && it != "null" } ?: getString(R.string.title_episode, n)
            val st = statusOf(season, n)
            val date = e.optString("released").take(10).takeIf { it.length == 10 && it != "null" }
            val row = design.listRow(statusIcon(st), "$n · $title", date, Trailing.None, value = if (isTracked && st != null) statusText(st) else null) { episodeSheet(season, n, st) }
            episodes.item(row.view)
        }
        if (eps.isEmpty()) episodes.item(design.listRow(null, getString(R.string.title_no_episodes), null, Trailing.None).view)
    }

    private fun monitorGroup(t: JSONObject) {
        val c = t.optJSONObject("counts") ?: JSONObject()
        val summary = if (c.optInt("missing") > 0) getString(R.string.series_summary, c.optInt("have"), c.optInt("total"), c.optInt("missing"))
            else getString(R.string.series_summary_all, c.optInt("have"), c.optInt("total"))
        val next = c.optLong("next").takeIf { it > 0 }?.let { getString(R.string.series_next_air, java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date(it))) }
        val g = design.group(seriesBox, getString(R.string.series_monitoring), listOfNotNull(summary, next).joinToString("\n"))
        g.item(design.switchRow(Icon.Bookmark, getString(R.string.series_monitored), null, t.optBoolean("monitored")) { on ->
            post("series/set", JSONObject().put("id", id).put("monitored", on))
        }.row.view)
        g.item(design.listRow(Icon.Search, getString(R.string.series_search_missing), getString(R.string.series_search_missing_body), Trailing.None) { searchNow(null, null) }.view)
        val o = t.optJSONObject("override") ?: JSONObject()
        val custom = o.optInt("maxResolution", -1) >= 0 || o.optInt("cutoff", -1) >= 0 || o.optInt("upgrade", -1) >= 0
        g.item(design.listRow(Icon.Tune, getString(R.string.series_quality), null, value = if (custom) null else getString(R.string.series_quality_follow)) { qualitySheet(t) }.view)
        g.item(design.listRow(Icon.Close, getString(R.string.series_stop), null, Trailing.None) {
            design.confirm(getString(R.string.series_stop_title, name), getString(R.string.series_stop_body), getString(R.string.series_stop), destructive = true) {
                mediaCall("POST", "series/remove", body = JSONObject().put("id", id)) { r -> r.onSuccess { loadTracked() }.onFailure { design.snackbar(it.text()) } }
            }
        }.view)
    }

    private fun post(path: String, body: JSONObject) = mediaCall("POST", path, body = body) { r ->
        r.onSuccess { tracked = it.takeIf { o -> o.has("tracked") } ?: tracked; if (it.has("tracked")) drawSeries() else loadTracked() }.onFailure { design.snackbar(it.text(), long = true) }
    }

    private fun searchNow(season: Int?, episode: Int?) {
        val b = JSONObject().put("id", id)
        season?.let { b.put("season", it) }; episode?.let { b.put("episode", it) }
        mediaCall("POST", "series/search", body = b) { r ->
            r.onSuccess { design.snackbar(if (it.optInt("queued") > 0) getString(R.string.series_searching, it.optInt("queued")) else getString(R.string.series_nothing_missing)); ui.postDelayed({ loadTracked() }, 1500) }
                .onFailure { design.snackbar(it.text(), long = true) }
        }
    }

    private val ui = android.os.Handler(android.os.Looper.getMainLooper())

    /** Asked every time a show is added: what should be monitored. */
    private fun askMode() = design.chooseMonitor(getString(R.string.series_monitor_title, name)) { mode ->
        design.snackbar(getString(R.string.title_looking))
        mediaCall("POST", "series/add", body = JSONObject().put("id", id).put("name", name).put("year", year).put("poster", poster).put("monitor", mode)) { r ->
            r.onSuccess { tracked = it; drawSeries(); design.snackbar(getString(R.string.series_now_monitoring, name)) }.onFailure { design.snackbar(it.text(), long = true) }
        }
    }

    private fun qualitySheet(t: JSONObject) {
        val o = t.optJSONObject("override") ?: JSONObject()
        val res = listOf(-1, 2160, 1080, 720, 480)
        fun resName(v: Int) = when (v) { -1 -> getString(R.string.series_follow); 2160 -> "4K"; 0 -> getString(R.string.series_never); else -> "${v}p" }
        val s = design.sheet(getString(R.string.series_quality), name)
        val g = design.group(s.body)
        fun pick(title: String, field: String, options: List<Int>) = design.choose(title, options.map { resName(it) to null }, options.indexOf(o.optInt(field, -1))) { i ->
            s.close(); post("series/set", JSONObject().put("id", id).put(field, options[i]))
        }
        g.item(design.listRow(Icon.Video, getString(R.string.series_quality_max), null, value = resName(o.optInt("maxResolution", -1))) { pick(getString(R.string.series_quality_max), "maxResolution", res) }.view)
        g.item(design.listRow(Icon.Refresh, getString(R.string.series_quality_cutoff), null, value = resName(o.optInt("cutoff", -1))) { pick(getString(R.string.series_quality_cutoff), "cutoff", res + 0) }.view)
        val up = listOf(-1, 1, 0); val upNames = listOf(getString(R.string.series_follow), getString(R.string.series_on), getString(R.string.series_off))
        g.item(design.listRow(Icon.Layers, getString(R.string.series_quality_upgrade), null, value = upNames[up.indexOf(o.optInt("upgrade", -1)).coerceAtLeast(0)]) {
            design.choose(getString(R.string.series_quality_upgrade), upNames.map { it to null }, up.indexOf(o.optInt("upgrade", -1))) { i -> s.close(); post("series/set", JSONObject().put("id", id).put("upgrade", up[i])) }
        }.view)
        s.done(); s.show()
    }

    /** What to do with one episode: download it now, or let the tracker handle it. */
    private fun episodeSheet(season: Int, episode: Int, st: String?) {
        val title = getString(R.string.title_episode_for, season, episode)
        val options = mutableListOf<Pair<String, String?>>(getString(R.string.title_download_best) to getString(R.string.title_best_body), getString(R.string.title_choose_stream) to null)
        val actions = mutableListOf<() -> Unit>({ best(season, episode, false) }, { pick(season, episode, false) })
        if (isTracked) {
            val on = monitoredOf(season, episode)
            options += (if (on) getString(R.string.series_ep_unmonitor) else getString(R.string.series_ep_monitor)) to null
            actions += { post("series/monitor", JSONObject().put("id", id).put("season", season).put("episode", episode).put("on", !on)) }
            if (st == "wanted" || st == "unmonitored") { options += getString(R.string.series_ep_search) to null; actions += { searchNow(season, episode) } }
        }
        design.choose(title, options, -1) { i -> actions[i]() }
    }

    private fun choice(season: Int, episode: Int?, pack: Boolean) {
        val title = if (pack) getString(R.string.title_season_pack_for, season) else getString(R.string.title_episode_for, season, episode ?: 0)
        design.choose(title, listOf(getString(R.string.title_download_best) to getString(R.string.title_best_body), getString(R.string.title_choose_stream) to null), -1) { i ->
            if (i == 0) best(season, episode, pack) else pick(season, episode, pack)
        }
    }

    private fun body(season: Int?, episode: Int?, pack: Boolean) = JSONObject().put("type", type).put("id", id).put("name", name)
        .put("year", year).put("poster", poster).put("pack", pack).apply {
            if (season != null) put("season", season)
            if (episode != null) put("episode", episode)
        }

    private fun added(release: String) = design.snackbar(getString(R.string.title_added, release), getString(R.string.nav_library)) {
        startActivity(Intent(this, LibraryActivity::class.java))
    }

    private fun best(season: Int?, episode: Int?, pack: Boolean) {
        design.snackbar(getString(R.string.title_looking))
        mediaCall("POST", "discover/quick", body = body(season, episode, pack)) { r ->
            r.onSuccess { added(it.optString("release")) }.onFailure { design.snackbar(it.text(), long = true) }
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
            r.onSuccess { o ->
                val streams = o.optJSONArray("streams") ?: JSONArray()
                val bestAt = o.optInt("best", -1)
                if (streams.length() == 0) {
                    s.body.addView(design.text(getString(if (o.optInt("addons") == 0) R.string.title_no_addons else R.string.title_no_streams), TypeStyle.BodyMedium, p.onSurfaceVariant))
                    return@onSuccess
                }
                s.body.addView(design.text(getString(R.string.title_streams_from, streams.length(), o.optInt("addons")), TypeStyle.BodyMedium, p.onSurfaceVariant), design.lp(bottom = Space.SM))
                val group = design.group(s.body)
                for (i in 0 until streams.length()) {
                    val st = streams.getJSONObject(i)
                    val ok = st.optBoolean("downloadable")
                    val size = st.optLong("size", 0).takeIf { it > 0 }?.let(::sizeText)
                    val seeds = if (st.isNull("seeders")) null else "↑${st.optInt("seeders")}"
                    val title = st.optString("quality").ifEmpty { st.optString("name").lineSequence().first() }
                    val detail = listOfNotNull(size, seeds, st.optString("addon").takeIf { it.isNotEmpty() }, if (i == bestAt) getString(R.string.title_best) else null, if (!ok) getString(R.string.title_not_downloadable) else null).joinToString(" · ")
                    group.item(design.listRow(null, title, detail + "\n" + st.optString("release"), Trailing.None) {
                        if (!ok) return@listRow design.snackbar(getString(R.string.title_not_downloadable_body), long = true)
                        s.close()
                        mediaCall("POST", "discover/download", body = body(season, episode, pack).put("stream", st)) { res ->
                            res.onSuccess { added(it.optString("release")) }.onFailure { e -> design.snackbar(e.text(), long = true) }
                        }
                    }.view)
                }
            }
        }
    }
}
