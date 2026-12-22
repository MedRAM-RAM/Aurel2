package com.aurel.home

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject

/** The movies and shows in your library, and the ones Aurel monitors. Imports waiting for you are one tap away. */
class LibraryActivity : MobileActivity() {
    private lateinit var cfg: Config
    private lateinit var content: LinearLayout
    private lateinit var notices: LinearLayout
    private lateinit var tools: LinearLayout
    private lateinit var field: MobileUi.Field
    private var subtitle: TextView? = null
    private var filter = 0
    private var query = ""
    private var items: List<LibraryIndex.Item> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cfg = Config(this)
        filter = savedInstanceState?.getInt("filter") ?: intent.getIntExtra("filter", 0)
        val page = design.page(LibraryActivity::class.java, getString(R.string.nav_library), " ")
        subtitle = page.findViewWithTag("subtitle")
        design.topAction(Icon.Search, getString(R.string.lib_search)) { toggleSearch() }
        design.topAction(Icon.Layers, getString(R.string.org_title)) { startActivity(Intent(this, OrganizerActivity::class.java)) }
        notices = design.column(); page.addView(notices)
        page.addView(design.segmented(listOf(getString(R.string.discover_all), getString(R.string.discover_movies), getString(R.string.discover_shows), getString(R.string.series_tab)), filter) { filter = it; load() }.view, design.lp(bottom = Space.SM))
        tools = design.column().apply { visibility = View.GONE }
        field = design.field(tools, getString(R.string.lib_search), "")
        field.edit.setSingleLine()
        field.edit.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) { query = s?.toString()?.trim().orEmpty(); if (filter == 3) load() else drawItems() }
        })
        page.addView(tools, design.lp(bottom = Space.SM))
        content = design.column(); page.addView(content)
        if (savedInstanceState == null) design.enter(page)
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putInt("filter", filter) }
    override fun onResumeUnlocked() { load(); loadNotices() }

    private fun toggleSearch() {
        val show = tools.visibility != View.VISIBLE
        tools.visibility = if (show) View.VISIBLE else View.GONE
        if (show) field.edit.requestFocus() else if (query.isNotEmpty()) field.edit.setText("")
    }

    private fun load() {
        if (filter == 3) return loadMonitored()
        background({ MediaHost.engine(this).library.items(30_000) }) { r ->
            if (filter == 3) return@background
            r.onFailure { content.removeAllViews(); content.addView(design.state(Icon.Alert, getString(R.string.discover_failed), it.text(), tone = Tone.Error)) }
            r.onSuccess { items = it; drawItems() }
        }
    }

    private fun toDiscover() = startActivity(Intent(this, DiscoverActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))

    private fun drawItems() {
        content.removeAllViews()
        subtitle?.text = getString(R.string.lib_counts_short, items.count { it.type == "movie" }, items.count { it.type == "series" })
        val shown = items.filter { filter == 0 || (it.type == "movie") == (filter == 1) }.filter { query.isEmpty() || it.name.contains(query, ignoreCase = true) }
        if (shown.isEmpty()) {
            if (query.isNotEmpty()) content.addView(design.state(Icon.Search, getString(R.string.discover_nothing, query), getString(R.string.lib_search_none)), design.lp(top = Space.LG))
            else content.addView(design.state(Icon.Video, getString(R.string.lib_empty), getString(R.string.lib_empty_body), getString(R.string.lib_go_discover)) { toDiscover() }, design.lp(top = Space.LG))
            return
        }
        val sorts = listOf("added" to R.string.lib_sort_added, "name" to R.string.discover_sort_name, "year" to R.string.discover_sort_newest)
        val at = sorts.indexOfFirst { it.first == cfg.librarySort }.coerceAtLeast(0)
        content.addView(design.chip(getString(R.string.discover_sort) + ": " + getString(sorts[at].second), Icon.Tune) {
            design.choose(getString(R.string.discover_sort), sorts.map { getString(it.second) to null }, at) { i -> cfg.librarySort = sorts[i].first; drawItems() }
        }, design.lp(-2, -2))
        val sorted = when (sorts[at].first) { "name" -> shown.sortedBy { it.name.lowercase() }; "year" -> shown.sortedByDescending { it.year ?: 0 }; else -> shown.sortedByDescending { it.added } }
        design.posterGrid(content, sorted.map { i -> GridItem(i.name, i.year?.toString(), LibraryIndex.poster(i)) { openTitle(i.type, i.imdb ?: i.id, i.name, i.year ?: 0, LibraryIndex.poster(i).orEmpty()) } })
    }

    /** What Aurel monitors: ways to the calendar, what is wanted, the history and imports, then the titles with their state. */
    private fun loadMonitored() {
        if (content.childCount == 0) content.addView(design.loading(getString(R.string.title_loading)))
        mediaCall("GET", "monitored/list") { r ->
            if (filter != 3) return@mediaCall
            content.removeAllViews()
            r.onFailure { content.addView(design.state(Icon.Alert, getString(R.string.discover_failed), it.text(), tone = Tone.Error)) }
            r.onSuccess { o ->
                val all = o.objects("items")
                val missing = all.sumOf { it.optJSONObject("counts")?.optInt("missing") ?: if (it.optString("status") == "wanted") 1 else 0 }
                subtitle?.text = getString(R.string.series_counts, all.size, missing)
                val row = design.row()
                listOf(R.string.series_chip_calendar to Icon.Calendar, R.string.series_chip_wanted to Icon.Search, R.string.series_chip_history to Icon.Clock, R.string.series_chip_import to Icon.Plus)
                    .forEachIndexed { i, (label, icon) -> row.addView(design.chip(getString(label), icon) { startActivity(Intent(this, MonitoredActivity::class.java).putExtra("tab", i)) }, design.lp(-2, -2, end = Space.SM)) }
                content.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row) })
                if (MediaHost.instance == null) content.addView(design.banner(Tone.Warning, Icon.Server, getString(R.string.series_server_off)).view, design.lp(bottom = Space.SM))
                if (all.isEmpty()) {
                    content.addView(design.state(Icon.Bookmark, getString(R.string.series_empty), getString(R.string.series_empty_body), getString(R.string.lib_go_discover)) { toDiscover() }, design.lp(top = Space.LG))
                    return@onSuccess
                }
                val shown = all.filter { query.isEmpty() || it.optString("name").contains(query, ignoreCase = true) }
                design.posterGrid(content, shown.map { s -> GridItem(s.optString("name"), stateOf(s), s.optString("poster").ifEmpty { null }) { openTitle(s) } })
            }
        }
    }

    private fun stateOf(s: JSONObject): String =
        if (!s.optBoolean("monitored")) statusText("unmonitored")
        else s.optJSONObject("counts")?.let { getString(R.string.series_card_have, it.optInt("have"), it.optInt("total")) } ?: statusText(s.optString("status"), movie = true)

    /** Lines for what goes on: files waiting for the user, and downloads. */
    private fun loadNotices() = mediaCall("GET", "library") { r ->
        notices.removeAllViews()
        val o = r.getOrNull() ?: return@mediaCall
        val waiting = o.optJSONObject("organizer")?.objects("review")?.size ?: 0
        if (waiting > 0) notices.addView(design.banner(Tone.Warning, Icon.Info, resources.getQuantityString(R.plurals.notice_review_body, waiting, waiting), null, getString(R.string.lib_show)) {
            startActivity(Intent(this, OrganizerActivity::class.java))
        }.view, design.lp(bottom = Space.SM))
        val active = o.objects("requests").count { it.optString("state") in setOf("downloading", "downloaded") }
        if (active > 0) notices.addView(design.banner(Tone.Primary, Icon.Download, getString(R.string.lib_downloading_n, active), o.text("hold")?.let { getString(holdText(it)) }, getString(R.string.lib_show)) {
            startActivity(Intent(this, DownloadsActivity::class.java))
        }.view, design.lp(bottom = Space.MD))
    }
}
