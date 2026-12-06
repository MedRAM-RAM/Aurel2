package com.aurel.home

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import org.json.JSONObject

/** Search movies and shows through the Stremio addons; a result opens [TitleActivity]. */
class DiscoverActivity : MobileActivity() {
    private val p get() = design.p
    private lateinit var results: LinearLayout
    private lateinit var field: MobileUi.Field
    private var type: String? = null
    private var searching = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = design.page(DiscoverActivity::class.java, getString(R.string.nav_discover))
        design.topAction(Icon.Plug, getString(R.string.discover_addons)) { addonsSheet() }

        field = design.field(page, getString(R.string.discover_search), "", hint = getString(R.string.discover_search_hint))
        field.edit.apply {
            setSingleLine(); imeOptions = EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { _, action, _ -> if (action == EditorInfo.IME_ACTION_SEARCH) { search(); true } else false }
        }
        val seg = design.segmented(listOf(getString(R.string.discover_all), getString(R.string.discover_movies), getString(R.string.discover_shows)), 0) { i ->
            type = listOf(null, "movie", "series")[i]
            if (field.value.isNotBlank()) search()
        }
        page.addView(seg.view, design.lp(top = Space.MD))
        page.addView(design.button(getString(R.string.discover_search_button), ButtonKind.Filled, Icon.Search) { search() }, design.lp(top = Space.MD))
        results = design.column()
        page.addView(results, design.lp(top = Space.LG))
        hint(getString(R.string.discover_empty_title), getString(R.string.discover_empty_body))
        if (savedInstanceState == null) design.enter(page)
    }

    private fun hint(title: String, body: String) {
        results.removeAllViews()
        results.addView(design.state(Icon.Search, title, body))
    }

    private fun search() {
        val q = field.value.trim()
        if (q.isEmpty()) return field.error(getString(R.string.discover_type_something))
        field.error(null)
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(field.edit.windowToken, 0)
        val mine = ++searching
        results.removeAllViews()
        results.addView(design.loading(getString(R.string.discover_searching)))
        val query = mutableMapOf("q" to q)
        type?.let { query["type"] = it }
        mediaCall("GET", "discover/search", query) { r ->
            if (mine != searching) return@mediaCall
            r.onFailure { hint(getString(R.string.discover_failed), it.text()) }
            r.onSuccess { o ->
                val list = o.optJSONArray("results")
                if (list == null || list.length() == 0) {
                    if (!o.optBoolean("searchable", true)) hint(getString(R.string.discover_no_catalog), getString(R.string.discover_no_catalog_body))
                    else hint(getString(R.string.discover_nothing, q), getString(R.string.discover_nothing_body))
                    return@onSuccess
                }
                results.removeAllViews()
                val group = design.group(results)
                for (i in 0 until list.length()) group.item(titleRow(list.getJSONObject(i)))
            }
        }
    }

    private fun titleRow(m: JSONObject): View {
        val v = design.row().apply {
            minimumHeight = design.dp(88)
            setPadding(design.dp(Space.MD), design.dp(Space.SM), design.dp(Space.MD), design.dp(Space.SM))
            isClickable = true; isFocusable = true
        }
        v.addView(design.poster(m.optString("poster").ifEmpty { null }, 48, 72), design.lp(design.dp(48), design.dp(72), end = Space.MD))
        val words = design.column()
        words.addView(design.text(m.optString("name"), TypeStyle.BodyLarge).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END })
        val kind = getString(if (m.optString("type") == "series") R.string.discover_show else R.string.discover_movie)
        words.addView(design.text(listOfNotNull(kind, m.optInt("year", 0).takeIf { it > 0 }?.toString()).joinToString(" · "), TypeStyle.BodyMedium, p.onSurfaceVariant))
        v.addView(words, design.lp(0, -2, 1f))
        v.setOnClickListener { open(m) }
        design.role(v, "android.widget.Button")
        return v
    }

    private fun open(m: JSONObject) = startActivity(Intent(this, TitleActivity::class.java)
        .putExtra("type", m.optString("type")).putExtra("id", m.optString("id")).putExtra("name", m.optString("name"))
        .putExtra("year", m.optInt("year", 0)).putExtra("poster", m.optString("poster")))

    // --- addons ----------------------------------------------------------------------------

    private fun addonsSheet() {
        val s = design.sheet(getString(R.string.discover_addons), getString(R.string.discover_addons_body))
        val url = design.field(s.body, getString(R.string.discover_addon_link), "", hint = "https://…/manifest.json")
        val list = design.column()
        fun fill(addons: org.json.JSONArray) {
            list.removeAllViews()
            for (i in 0 until addons.length()) {
                val a = addons.getJSONObject(i)
                val resources = (0 until a.getJSONArray("resources").length()).joinToString(", ") { a.getJSONArray("resources").getString(it) }
                val row = design.switchRow(null, a.optString("name"), resources.ifEmpty { a.optString("description") }, a.optBoolean("enabled")) { on ->
                    mediaCall("POST", "discover/addons/toggle", body = JSONObject().put("url", a.getString("url")).put("enabled", on)) { r -> r.onFailure { design.snackbar(it.text()) } }
                }
                list.addView(row.row.view, design.lp(top = Space.SM))
                val actions = design.row()
                fun act(label: String, kind: ButtonKind = ButtonKind.Text, path: String, extra: JSONObject.() -> Unit = {}) =
                    actions.addView(design.button(label, kind, compact = true) {
                        mediaCall("POST", "discover/addons/$path", body = JSONObject().put("url", a.getString("url")).apply(extra)) { r ->
                            r.onSuccess { fill(it.getJSONArray("addons")) }.onFailure { design.snackbar(it.text()) }
                        }
                    })
                act(getString(R.string.discover_up), path = "move") { put("up", true) }
                act(getString(R.string.discover_down), path = "move") { put("up", false) }
                act(getString(R.string.common_remove), ButtonKind.DangerText, "remove")
                list.addView(actions)
            }
            if (addons.length() == 0) list.addView(design.text(getString(R.string.discover_no_addons), TypeStyle.BodyMedium, p.onSurfaceVariant), design.lp(top = Space.MD))
        }
        s.body.addView(design.button(getString(R.string.discover_add), ButtonKind.Tonal, Icon.Plus) {
            url.error(null)
            val link = url.value.trim()
            if (link.isEmpty()) return@button url.error(getString(R.string.discover_addon_link_missing))
            mediaCall("POST", "discover/addons", body = JSONObject().put("url", link)) { r ->
                r.onSuccess { url.edit.setText(""); fill(it.getJSONArray("addons")) }.onFailure { url.error(it.text()) }
            }
        }, design.lp(top = Space.MD))
        s.body.addView(list, design.lp(top = Space.LG))
        s.done(); s.show()
        mediaCall("GET", "discover/addons") { r -> r.onSuccess { fill(it.getJSONArray("addons")) }.onFailure { design.snackbar(it.text()) } }
    }
}
