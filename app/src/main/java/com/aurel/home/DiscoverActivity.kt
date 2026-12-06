package com.aurel.home

import android.content.Intent
import android.os.Bundle
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import org.json.JSONObject

/** Browse the catalogs of your Stremio addons, or search them; a title opens [TitleActivity]. */
class DiscoverActivity : MobileActivity() {
    private val p get() = design.p
    private lateinit var field: MobileUi.Field
    private lateinit var picker: LinearLayout
    private lateinit var grid: LinearLayout
    private var type = "movie"
    private var catalogs: List<JSONObject>? = null
    private var chosen = -1
    private var genre: String? = null
    private var query = ""
    private var skip = 0
    private var token = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = design.page(DiscoverActivity::class.java, getString(R.string.nav_discover))
        field = design.field(page, getString(R.string.discover_search), "", hint = getString(R.string.discover_search_hint))
        field.edit.apply {
            setSingleLine(); imeOptions = EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { _, action, _ -> if (action == EditorInfo.IME_ACTION_SEARCH) { startSearch(); true } else false }
        }
        val seg = design.segmented(listOf(getString(R.string.discover_movies), getString(R.string.discover_shows)), 0) { i ->
            type = if (i == 0) "movie" else "series"; chosen = -1; genre = null; reload()
        }
        page.addView(seg.view, design.lp(top = Space.MD))
        picker = design.column(); page.addView(picker, design.lp(top = Space.MD))
        grid = design.column(); page.addView(grid)
        if (savedInstanceState == null) design.enter(page)
        mediaCall("GET", "discover/catalogs") { r ->
            r.onFailure { message(it.text()) }
            r.onSuccess { o -> catalogs = o.optJSONArray("catalogs")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.orEmpty(); reload() }
        }
    }

    private fun ofType() = catalogs.orEmpty().filter { it.optString("type") == type }

    private fun message(text: String, title: String = getString(R.string.discover_failed)) {
        grid.removeAllViews()
        grid.addView(design.state(Icon.Search, title, text), design.lp(top = Space.LG))
    }

    private fun startSearch() {
        query = field.value.trim()
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(field.edit.windowToken, 0)
        reload()
    }

    /** Draws the catalog and genre pickers (or nothing while searching) and loads the first page. */
    private fun reload() {
        skip = 0
        grid.removeAllViews(); picker.removeAllViews()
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
        val call = if (query.isNotEmpty()) mediaCallFor("discover/search", mapOf("q" to query, "type" to type))
        else ofType().getOrNull(chosen)?.let { c ->
            mediaCallFor("discover/browse", buildMap {
                put("url", c.optString("url")); put("type", c.optString("type")); put("id", c.optString("id")); put("skip", skip.toString())
                genre?.let { put("genre", it) }
            })
        } ?: return
        call { r ->
            if (mine != token) return@call
            if (!more) grid.removeAllViews() else grid.removeViewAt(grid.childCount - 1)
            r.onFailure { if (!more) message(it.text()) else design.snackbar(it.text()) }
            r.onSuccess { o ->
                val list = o.optJSONArray("results")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.orEmpty()
                if (list.isEmpty() && !more) {
                    if (query.isNotEmpty() && !o.optBoolean("searchable", true)) message(getString(R.string.discover_no_catalog_body), getString(R.string.discover_no_catalog))
                    else message(getString(R.string.discover_nothing_body), if (query.isNotEmpty()) getString(R.string.discover_nothing, query) else getString(R.string.discover_empty_catalog))
                    return@onSuccess
                }
                skip += list.size
                design.posterGrid(grid, list.map { m ->
                    GridItem(m.optString("name"), m.optInt("year", 0).takeIf { it > 0 }?.toString(), m.optString("poster").ifEmpty { null }) { open(m) }
                })
                if (query.isEmpty() && list.size >= 20) grid.addView(design.button(getString(R.string.discover_more), ButtonKind.Tonal, Icon.Plus) { load() }, design.lp(top = Space.LG))
            }
        }
    }

    private fun mediaCallFor(path: String, query: Map<String, String>): ((Result<JSONObject>) -> Unit) -> Unit =
        { done -> mediaCall("GET", path, query, done = done) }

    private fun open(m: JSONObject) = startActivity(Intent(this, TitleActivity::class.java)
        .putExtra("type", m.optString("type").ifEmpty { type }).putExtra("id", m.optString("id")).putExtra("name", m.optString("name"))
        .putExtra("year", m.optInt("year", 0)).putExtra("poster", m.optString("poster")))
}
