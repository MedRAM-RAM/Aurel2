package com.aurel.home

import android.os.Bundle
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import org.json.JSONArray
import org.json.JSONObject

/** Browse the catalogs of your Stremio addons, search them, or open the titles saved for later; a title opens [TitleActivity]. */
class DiscoverActivity : MobileActivity() {
    private val p get() = design.p
    private lateinit var cfg: Config
    private lateinit var field: MobileUi.Field
    private lateinit var picker: LinearLayout
    private lateinit var recent: LinearLayout
    private lateinit var bar: LinearLayout
    private lateinit var grid: LinearLayout
    /** 0 movies, 1 shows, 2 saved for later. */
    private var mode = 0
    private val type get() = if (mode == 1) "series" else "movie"
    private var catalogs: List<JSONObject>? = null
    private var chosen = -1
    private var genre: String? = null
    private var query = ""
    private var skip = 0
    private var token = 0
    private var sort = DiscoverCore.Sort.DEFAULT
    private var era = DiscoverCore.Era.ANY
    /** Every title loaded for the current list; [render] shows them sorted and filtered. */
    private val items = mutableListOf<StremioCore.MetaPreview>()
    private var canLoadMore = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cfg = Config(this)
        val page = design.page(DiscoverActivity::class.java, getString(R.string.nav_discover))
        field = design.field(page, getString(R.string.discover_search), "", hint = getString(R.string.discover_search_hint))
        field.edit.apply {
            setSingleLine(); imeOptions = EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { _, action, _ -> if (action == EditorInfo.IME_ACTION_SEARCH) { startSearch(); true } else false }
            setOnFocusChangeListener { _, _ -> drawRecent() }
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) {
                    if (!::grid.isInitialized) return
                    drawRecent()
                    if (mode == 2 || (s.isNullOrBlank() && query.isNotEmpty())) {
                        query = s?.toString()?.trim().orEmpty()
                        reload()
                    }
                }
            })
        }
        recent = design.column(); page.addView(recent)
        val seg = design.segmented(listOf(getString(R.string.discover_movies), getString(R.string.discover_shows), getString(R.string.discover_later)), 0) { i ->
            // A private filter on the saved list must not be sent to addons on a tab change.
            if (mode == 2 && i != 2) field.edit.text.clear()
            mode = i; chosen = -1; genre = null
            field.edit.hint = getString(if (mode == 2) R.string.discover_saved_search else R.string.discover_search_hint)
            reload()
        }
        page.addView(seg.view, design.lp(top = Space.MD))
        picker = design.column(); page.addView(picker, design.lp(top = Space.MD))
        bar = design.column(); page.addView(bar)
        grid = design.column(); page.addView(grid)
        if (savedInstanceState == null) design.enter(page)
        reload()
    }

    /** Coming back from the addons, a title or the settings: only what changed there is loaded again. */
    override fun onResumeUnlocked() {
        if (mode == 2) reload()
        mediaCall("GET", "discover/catalogs") { r ->
            r.onFailure {
                if (catalogs == null) { catalogs = emptyList(); if (mode != 2 && query.isEmpty()) message(it.text()) }
            }
            r.onSuccess { o ->
                val fresh = o.objects("catalogs")
                if (fresh.toString() == catalogs?.toString()) return@onSuccess
                catalogs = fresh; chosen = -1; genre = null
                if (mode != 2 && query.isEmpty()) reload()
            }
        }
        mediaCall("GET", "library/known") { r ->
            r.onSuccess { o ->
                val now = o.strings("have").toSet() to o.strings("monitored").toSet()
                if (now != known) { known = now; if (items.isNotEmpty()) render() }
            }
        }
    }

    /** What is in the library, and what is monitored: marked on the posters. */
    private var known: Pair<Set<String>, Set<String>> = emptySet<String>() to emptySet()

    private fun ofType() = catalogs.orEmpty().filter { it.optString("type") == type }

    private fun message(text: String, title: String = getString(R.string.discover_failed)) {
        grid.removeAllViews(); bar.removeAllViews()
        grid.addView(design.state(Icon.Search, title, text), design.lp(top = Space.LG))
    }

    private fun startSearch() {
        query = field.value.trim()
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(field.edit.windowToken, 0)
        if (mode != 2 && query.isNotEmpty()) cfg.searchHistory = DiscoverCore.remember(cfg.searchHistory, query)
        field.edit.clearFocus()
        drawRecent()
        reload()
    }

    /** The last searches as chips under the field while it has focus and is empty. */
    private fun drawRecent() {
        recent.removeAllViews()
        val history = cfg.searchHistory
        if (mode == 2 || history.isEmpty() || !field.edit.hasFocus() || field.value.isNotEmpty()) return
        val flow = FlowLayout(this, design.dp(Space.SM), 0)
        history.forEach { q ->
            flow.addView(design.chip(q, Icon.Clock) { field.edit.setText(q); startSearch() })
        }
        flow.addView(design.chip(getString(R.string.discover_clear_history), Icon.Close) { cfg.searchHistory = emptyList(); drawRecent() })
        recent.addView(flow, design.lp(top = Space.SM))
    }

    /** Draws the catalog and genre pickers (or nothing while searching) and loads the first page. */
    private fun reload() {
        skip = 0; items.clear(); canLoadMore = false
        token++
        grid.removeAllViews(); picker.removeAllViews(); bar.removeAllViews()
        if (mode == 2) {
            val saved = cfg.watchLater
            if (saved.isEmpty()) return message(getString(R.string.discover_later_empty_body), getString(R.string.discover_later_empty))
            items.addAll(DiscoverCore.searchSaved(saved, query))
            if (items.isEmpty()) return message(getString(R.string.discover_nothing_body), getString(R.string.discover_nothing, query))
            render(); return
        }
        if (query.isNotEmpty()) { load(); return }
        val list = ofType()
        if (catalogs == null) { grid.addView(design.loading(getString(R.string.discover_searching))); return }
        if (list.isEmpty()) return message(getString(R.string.discover_no_catalog_body), getString(R.string.discover_no_catalog))
        if (chosen !in list.indices) chosen = 0
        val c = list[chosen]
        val g = design.group(picker)
        g.item(design.listRow(Icon.Layers, getString(R.string.discover_catalog), c.optString("addon"), value = c.optString("name")) {
            design.choose(getString(R.string.discover_catalog), list.map { it.optString("name") to it.optString("addon") }, chosen) { i -> chosen = i; genre = null; reload() }
        }.view)
        val genres = c.optJSONArray("genres")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
        if (genres.isNotEmpty()) {
            val all = if (c.optBoolean("genreRequired")) emptyList() else listOf(getString(R.string.discover_all_genres))
            val options = all + genres
            if (genre == null && all.isEmpty()) genre = genres.first()
            g.item(design.listRow(Icon.Tune, getString(R.string.discover_genre), null, value = genre ?: all.firstOrNull()) {
                design.choose(getString(R.string.discover_genre), options.map { it to null }, options.indexOf(genre ?: all.firstOrNull())) { i ->
                    genre = if (all.isNotEmpty() && i == 0) null else options[i]; reload()
                }
            }.view)
        }
        load()
    }

    private fun load() {
        val mine = ++token
        val more = skip > 0
        if (!more) { grid.removeAllViews(); grid.addView(design.loading(getString(R.string.discover_searching))) }
        val call = if (query.isNotEmpty()) mediaCallFor("discover/search", buildMap {
            put("q", query); put("type", type)
        })
        else ofType().getOrNull(chosen)?.let { c ->
            mediaCallFor("discover/browse", buildMap {
                put("url", c.optString("url")); put("type", c.optString("type")); put("id", c.optString("id")); put("skip", skip.toString())
                genre?.let { put("genre", it) }
            })
        } ?: return
        call { r ->
            if (mine != token) return@call
            r.onFailure {
                if (!more) message(it.text()) else { design.snackbar(it.text()); render() }
            }
            r.onSuccess { o ->
                val list = StremioCore.parseMetas(JSONObject().put("metas", o.optJSONArray("results") ?: JSONArray()))
                if (list.isEmpty() && !more) {
                    if (query.isNotEmpty() && !o.optBoolean("searchable", true)) message(getString(R.string.discover_no_catalog_body), getString(R.string.discover_no_catalog))
                    else message(getString(R.string.discover_nothing_body), if (query.isNotEmpty()) getString(R.string.discover_nothing, query) else getString(R.string.discover_empty_catalog))
                    return@onSuccess
                }
                skip += list.size
                val added = DiscoverCore.appendPage(items, list)
                canLoadMore = added && query.isEmpty() && (if (o.has("more")) o.optBoolean("more") else list.size >= 20)
                render()
            }
        }
    }

    /** Sort and era buttons, then the poster grid of everything loaded so far. */
    private fun render() {
        bar.removeAllViews(); grid.removeAllViews()
        val flow = FlowLayout(this, design.dp(Space.SM), 0)
        flow.addView(design.chip(getString(R.string.discover_sort) + ": " + sortName(sort), Icon.Tune) {
            val all = DiscoverCore.Sort.values().toList()
            design.choose(getString(R.string.discover_sort), all.map { sortName(it) to null }, all.indexOf(sort)) { i -> sort = all[i]; render() }
        })
        flow.addView(design.chip(getString(R.string.discover_era) + ": " + eraName(era), Icon.Calendar) {
            val all = DiscoverCore.Era.values().toList()
            design.choose(getString(R.string.discover_era), all.map { eraName(it) to null }, all.indexOf(era)) { i -> era = all[i]; render() }
        })
        bar.addView(flow, design.lp(top = Space.SM))
        val shown = DiscoverCore.apply(items, sort, era)
        if (shown.isEmpty()) {
            grid.addView(design.state(Icon.Search, getString(R.string.discover_filter_empty),
                getString(R.string.discover_filter_empty_body), getString(R.string.discover_reset_era)) {
                era = DiscoverCore.Era.ANY
                render()
            }, design.lp(top = Space.LG))
        } else {
            design.posterGrid(grid, shown.map { m ->
                val badge = when (m.id) { in known.first -> Icon.Check to R.string.title_in_library; in known.second -> Icon.Bookmark to R.string.series_monitored; else -> null }
                GridItem(m.name, m.year?.toString(), m.poster, badge?.first, badge?.second?.let(::getString)) { openTitle(m.type.ifEmpty { type }, m.id, m.name, m.year ?: 0, m.poster.orEmpty()) }
            })
        }
        if (canLoadMore) grid.addView(design.button(getString(R.string.discover_more), ButtonKind.Tonal, Icon.Plus) { load() }, design.lp(top = Space.LG))
    }

    private fun sortName(s: DiscoverCore.Sort) = getString(when (s) {
        DiscoverCore.Sort.DEFAULT -> R.string.discover_sort_default
        DiscoverCore.Sort.NEWEST -> R.string.discover_sort_newest
        DiscoverCore.Sort.OLDEST -> R.string.discover_sort_oldest
        DiscoverCore.Sort.NAME -> R.string.discover_sort_name
    })

    private fun eraName(e: DiscoverCore.Era) = getString(when (e) {
        DiscoverCore.Era.ANY -> R.string.discover_era_any
        DiscoverCore.Era.NEW -> R.string.discover_era_new
        DiscoverCore.Era.TENS -> R.string.discover_era_tens
        DiscoverCore.Era.NOUGHTS -> R.string.discover_era_noughts
        DiscoverCore.Era.OLDER -> R.string.discover_era_older
    })

    private fun mediaCallFor(path: String, query: Map<String, String>): ((Result<JSONObject>) -> Unit) -> Unit =
        { done -> mediaCall("GET", path, query, done = done) }
}
