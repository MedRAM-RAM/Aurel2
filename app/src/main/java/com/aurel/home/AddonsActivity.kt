package com.aurel.home

import android.content.ClipboardManager
import android.os.Bundle
import android.widget.LinearLayout
import org.json.JSONArray
import org.json.JSONObject

/** Settings > Addons: Stremio addons (Nuvio uses the same ones), sorted by what they give: sources, subtitles, catalogs and metadata. */
class AddonsActivity : MobileActivity() {
    private val p get() = design.p
    private lateinit var list: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = design.page(null, getString(R.string.addons_title), back = true)
        design.topAction(Icon.Plus, getString(R.string.addons_add)) { addSheet() }
        page.addView(design.text(getString(R.string.addons_body), TypeStyle.BodyMedium, p.onSurfaceVariant))
        page.addView(design.button(getString(R.string.addons_add), ButtonKind.Filled, Icon.Plus) { addSheet() }, design.lp(top = Space.MD))
        list = design.column(); page.addView(list)
        if (savedInstanceState == null) design.enter(page)
        reload()
    }

    private fun reload() {
        mediaCall("GET", "discover/addons") { r ->
            r.onFailure { design.snackbar(it.text()) }
            r.onSuccess { draw(it.getJSONArray("addons")) }
        }
    }

    private fun draw(addons: JSONArray) {
        list.removeAllViews()
        val all = (0 until addons.length()).map { addons.getJSONObject(it) }
        if (all.isEmpty()) { list.addView(design.state(Icon.Plug, getString(R.string.addons_none), getString(R.string.addons_none_body)), design.lp(top = Space.LG)); return }
        val sections = listOf("sources" to R.string.addons_sources, "subtitles" to R.string.addons_subtitles, "catalogs" to R.string.addons_catalogs)
        val bodies = mapOf("sources" to R.string.addons_sources_body, "subtitles" to R.string.addons_subtitles_body, "catalogs" to R.string.addons_catalogs_body)
        for ((kind, title) in sections) {
            val mine = all.filter { a -> a.optJSONArray("kinds")?.let { k -> (0 until k.length()).any { k.getString(it) == kind } } == true }
            if (mine.isEmpty()) continue
            val g = design.group(list, getString(title), getString(bodies.getValue(kind)))
            for (a in mine) g.item(row(a, kind))
        }
        val other = all.filter { it.optJSONArray("kinds")?.length() == 0 }
        if (other.isNotEmpty()) { val g = design.group(list, getString(R.string.addons_other)); for (a in other) g.item(row(a, "")) }
    }

    private fun row(a: JSONObject, kind: String): LinearLayout {
        val detail = when (kind) {
            "catalogs" -> a.optJSONArray("catalogs")?.let { c -> (0 until minOf(c.length(), 3)).joinToString(", ") { c.getString(it) } }
            else -> a.optString("description")
        }.orEmpty().ifEmpty { a.optString("description") }
        val s = design.switchRow(null, a.optString("name") + "  " + a.optString("version"), detail.takeIf { it.isNotEmpty() }, a.optBoolean("enabled")) { on ->
            mediaCall("POST", "discover/addons/toggle", body = JSONObject().put("url", a.getString("url")).put("enabled", on)) { r -> r.onFailure { e -> design.snackbar(e.text()) } }
        }
        s.row.end.addView(design.iconButton(Icon.Info, getString(R.string.addons_details)) { details(a) }, 0)
        return s.row.view
    }

    private fun strings(a: JSONArray?) = a?.let { x -> (0 until x.length()).map { x.getString(it) } }.orEmpty()

    private fun details(a: JSONObject) {
        val s = design.sheet(a.optString("name"), a.optString("version"))
        a.optString("description").takeIf { it.isNotEmpty() }?.let { s.body.addView(design.text(it, TypeStyle.BodyMedium, p.onSurfaceVariant)) }
        val kinds = strings(a.optJSONArray("kinds")).map { getString(when (it) { "sources" -> R.string.addons_sources; "subtitles" -> R.string.addons_subtitles; else -> R.string.addons_catalogs }) }
        fun line(label: Int, values: List<String>) {
            if (values.isEmpty()) return
            s.body.addView(design.text(getString(label), TypeStyle.TitleSmall), design.lp(top = Space.MD))
            s.body.addView(design.text(values.joinToString(", "), TypeStyle.BodyMedium, p.onSurfaceVariant))
        }
        line(R.string.addons_gives, kinds)
        line(R.string.addons_types, strings(a.optJSONArray("types")))
        line(R.string.addons_lists, strings(a.optJSONArray("catalogs")))
        s.body.addView(design.text(a.optString("url"), TypeStyle.BodySmall, p.onSurfaceVariant).apply { setTextIsSelectable(true) }, design.lp(top = Space.MD))
        val actions = design.row()
        fun act(label: String, kind: ButtonKind, path: String, extra: JSONObject.() -> Unit = {}) = actions.addView(design.button(label, kind, compact = true) {
            mediaCall("POST", "discover/addons/$path", body = JSONObject().put("url", a.getString("url")).apply(extra)) { r ->
                r.onSuccess { s.close(); draw(it.getJSONArray("addons")) }.onFailure { e -> design.snackbar(e.text()) }
            }
        })
        act(getString(R.string.discover_up), ButtonKind.Tonal, "move") { put("up", true) }
        act(getString(R.string.discover_down), ButtonKind.Tonal, "move") { put("up", false) }
        act(getString(R.string.common_remove), ButtonKind.DangerText, "remove")
        s.body.addView(actions, design.lp(top = Space.LG))
        s.done(); s.show()
    }

    private fun addSheet() {
        val s = design.sheet(getString(R.string.addons_add), getString(R.string.addons_add_body))
        val url = design.field(s.body, getString(R.string.discover_addon_link), "", hint = "https://…/manifest.json")
        s.body.addView(design.button(getString(R.string.addons_paste), ButtonKind.Text, Icon.Copy, compact = true) {
            val clip = getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text?.toString()
            if (!clip.isNullOrBlank()) url.edit.setText(clip.trim())
        }, design.lp(top = Space.SM))
        s.actions(getString(R.string.discover_add)) {
            url.error(null)
            val link = url.value.trim()
            if (link.isEmpty()) { url.error(getString(R.string.discover_addon_link_missing)); return@actions false }
            mediaCall("POST", "discover/addons", body = JSONObject().put("url", link)) { r ->
                r.onSuccess { draw(it.getJSONArray("addons")); design.snackbar(getString(R.string.addons_added)) }.onFailure { e -> design.snackbar(e.text(), long = true) }
            }
            true
        }
        s.show()
    }
}
