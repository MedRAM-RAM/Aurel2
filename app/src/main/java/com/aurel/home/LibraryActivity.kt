package com.aurel.home

import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject

/** The movies and shows in your library. Downloads, the organizer and the Stremio addon are under Settings. */
class LibraryActivity : MobileActivity() {
    private lateinit var content: LinearLayout
    private lateinit var downloads: LinearLayout
    private var subtitle: TextView? = null
    private var filter = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = design.page(LibraryActivity::class.java, getString(R.string.nav_library), " ")
        subtitle = page.findViewWithTag("subtitle")
        design.topAction(Icon.Tune, getString(R.string.org_title)) { startActivity(Intent(this, OrganizerActivity::class.java)) }
        downloads = design.column(); page.addView(downloads)
        val seg = design.segmented(listOf(getString(R.string.discover_all), getString(R.string.discover_movies), getString(R.string.discover_shows), getString(R.string.series_tab)), 0) { filter = it; load() }
        page.addView(seg.view, design.lp(bottom = Space.SM))
        content = design.column(); page.addView(content)
        if (savedInstanceState == null) design.enter(page)
    }

    override fun onResumeUnlocked() { load(); checkDownloads() }

    private fun load() {
        if (filter == 3) return loadSeries()
        background({ LibraryIndex.scan(MediaHost.dirs(this)) }) { r ->
            content.removeAllViews()
            r.onFailure { content.addView(design.state(Icon.Alert, getString(R.string.discover_failed), it.text(), tone = Tone.Error)) }
            r.onSuccess { all ->
                val movies = all.count { it.type == "movie" }; val shows = all.count { it.type == "series" }
                subtitle?.text = getString(R.string.lib_counts_short, movies, shows)
                val items = all.filter { filter == 0 || (filter == 1 && it.type == "movie") || (filter == 2 && it.type == "series") }
                if (items.isEmpty()) {
                    content.addView(design.state(Icon.Video, getString(R.string.lib_empty), getString(R.string.lib_empty_body), getString(R.string.lib_go_discover)) {
                        startActivity(Intent(this, DiscoverActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                    }, design.lp(top = Space.LG))
                    return@onSuccess
                }
                design.posterGrid(content, items.map { i ->
                    GridItem(i.name, i.year?.toString(), LibraryIndex.poster(i)) { open(i) }
                })
            }
        }
    }

    /** The monitored shows: quick links to the calendar, what is wanted, the history and imports, then the shows with how many episodes are in. */
    private fun loadSeries() {
        content.removeAllViews()
        content.addView(design.loading(getString(R.string.title_loading)))
        mediaCall("GET", "series/list") { r ->
            content.removeAllViews()
            r.onFailure { content.addView(design.state(Icon.Alert, getString(R.string.discover_failed), it.text(), tone = Tone.Error)) }
            r.onSuccess { o ->
                val list = o.getJSONArray("series").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
                subtitle?.text = getString(R.string.series_counts, list.size, list.sumOf { it.getJSONObject("counts").optInt("missing") })
                val chips = android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
                val row = design.row()
                listOf(R.string.series_chip_calendar to Icon.Calendar, R.string.series_chip_wanted to Icon.Search, R.string.series_chip_history to Icon.Clock, R.string.series_chip_import to Icon.Plus)
                    .forEachIndexed { i, (label, icon) -> row.addView(design.chip(getString(label), icon) { startActivity(Intent(this, SeriesActivity::class.java).putExtra("tab", i)) }, design.lp(-2, -2, end = Space.SM)) }
                chips.addView(row); content.addView(chips)
                if (MediaHost.instance == null) content.addView(design.banner(Tone.Warning, Icon.Server, getString(R.string.series_server_off)).view, design.lp(bottom = Space.SM))
                if (list.isEmpty()) {
                    content.addView(design.state(Icon.Bookmark, getString(R.string.series_empty), getString(R.string.series_empty_body), getString(R.string.lib_go_discover)) {
                        startActivity(Intent(this, DiscoverActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                    }, design.lp(top = Space.LG))
                    return@onSuccess
                }
                design.posterGrid(content, list.map { s ->
                    val c = s.getJSONObject("counts")
                    GridItem(s.optString("name"), getString(R.string.series_card_have, c.optInt("have"), c.optInt("total")), s.optString("poster").ifEmpty { null }) {
                        startActivity(Intent(this, TitleActivity::class.java).putExtra("type", "series").putExtra("id", s.optString("id"))
                            .putExtra("name", s.optString("name")).putExtra("year", s.optInt("year", 0)).putExtra("poster", s.optString("poster")))
                    }
                })
            }
        }
    }

    private fun open(i: LibraryIndex.Item) {
        if (i.imdb == null) return design.snackbar(getString(R.string.lib_no_details))
        startActivity(Intent(this, TitleActivity::class.java).putExtra("type", i.type).putExtra("id", i.imdb)
            .putExtra("name", i.name).putExtra("year", i.year ?: 0).putExtra("poster", LibraryIndex.poster(i).orEmpty()))
    }

    /** A line when something is downloading, leading to the downloads list. */
    private fun checkDownloads() {
        mediaCall("GET", "library") { r ->
            downloads.removeAllViews()
            val reqs = r.getOrNull()?.optJSONArray("requests") ?: return@mediaCall
            val active = (0 until reqs.length()).count { reqs.getJSONObject(it).optString("state") in setOf("downloading", "downloaded") }
            if (active > 0) downloads.addView(design.banner(Tone.Primary, Icon.Download, getString(R.string.lib_downloading_n, active), null, getString(R.string.lib_show)) {
                startActivity(Intent(this, DownloadsActivity::class.java))
            }.view, design.lp(bottom = Space.MD))
        }
    }
}
