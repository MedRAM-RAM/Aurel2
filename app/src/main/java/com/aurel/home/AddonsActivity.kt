package com.aurel.home

import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.LinearLayout
import org.json.JSONObject

/** Settings > Addons: Stremio addons (Nuvio uses the same ones), sorted by what they give: sources, subtitles, catalogs and metadata. */
class AddonsActivity : MobileActivity() {
    private val p get() = design.p
    private lateinit var list: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = design.page(null, getString(R.string.addons_title), back = true)
        design.topAction(Icon.Refresh, getString(R.string.addons_refresh)) { refresh() }
        design.topAction(Icon.Plus, getString(R.string.addons_add)) { addSheet() }
        page.addView(design.text(getString(R.string.addons_body), TypeStyle.BodyMedium, p.onSurfaceVariant))
        list = design.column(); page.addView(list)
        if (savedInstanceState == null) design.enter(page)
    }

    override fun onResumeUnlocked() {
        offerLink()
        mediaCall("GET", "discover/addons") { r -> r.onFailure { design.snackbar(it.text()) }.onSuccess(::draw) }
    }

    /** Reads every addon again: after its settings changed on its page, its lists and what it gives change too. */
    private fun refresh() {
        design.snackbar(getString(R.string.addons_refreshing))
        mediaCall("POST", "discover/addons/refresh") { r -> r.onFailure { design.snackbar(it.text(), long = true) }.onSuccess { draw(it); design.snackbar(getString(R.string.addons_refreshed)) } }
    }

    private fun draw(o: JSONObject) {
        list.removeAllViews()
        val all = o.objects("addons")
        if (all.isEmpty()) { list.addView(design.state(Icon.Plug, getString(R.string.addons_none), getString(R.string.addons_none_body), getString(R.string.addons_add)) { addSheet() }, design.lp(top = Space.LG)); return }
        val sections = listOf("sources" to R.string.addons_sources, "subtitles" to R.string.addons_subtitles, "catalogs" to R.string.addons_catalogs)
        val bodies = mapOf("sources" to R.string.addons_sources_body, "subtitles" to R.string.addons_subtitles_body, "catalogs" to R.string.addons_catalogs_body)
        for ((kind, title) in sections) {
            val mine = all.filter { a -> kind in a.strings("kinds") }
            if (mine.isEmpty()) continue
            val g = design.group(list, getString(title), getString(bodies.getValue(kind)))
            for (a in mine) g.item(row(a, kind))
        }
        val other = all.filter { it.strings("kinds").isEmpty() }
        if (other.isNotEmpty()) { val g = design.group(list, getString(R.string.addons_other)); for (a in other) g.item(row(a, "")) }
    }

    private fun row(a: JSONObject, kind: String): LinearLayout {
        val about = a.strings("catalogs").take(3).takeIf { kind == "catalogs" && it.isNotEmpty() }?.joinToString(", ") ?: a.optString("description")
        val detail = listOfNotNull(about.ifEmpty { null }, health(a)).joinToString("\n")
        val s = design.switchRow(null, a.optString("name") + "  " + a.optString("version"), detail.ifEmpty { null }, a.optBoolean("enabled")) { on ->
            mediaCall("POST", "discover/addons/toggle", body = JSONObject().put("url", a.getString("url")).put("enabled", on)) { r -> r.onFailure { e -> design.snackbar(e.text()) } }
        }
        s.row.end.addView(design.iconButton(Icon.Info, getString(R.string.addons_details)) { details(a) }, 0)
        return s.row.view
    }

    /** How the addon answered lately; null before it was asked anything. */
    private fun health(a: JSONObject): String? {
        val h = a.optJSONObject("health") ?: return null
        val ms = h.optLong("ms")
        return when {
            h.optInt("fails") > 0 -> getString(if (h.optBoolean("resting")) R.string.addons_resting else R.string.addons_failing, h.text("error").orEmpty())
            ms > 0 -> getString(if (ms > 5000) R.string.addons_slow else R.string.addons_fast, ms / 1000.0)
            else -> null
        }
    }

    private fun details(a: JSONObject) {
        val s = design.sheet(a.optString("name"), a.optString("version"))
        a.optString("description").takeIf { it.isNotEmpty() }?.let { s.body.addView(design.text(it, TypeStyle.BodyMedium, p.onSurfaceVariant)) }
        val kinds = a.strings("kinds").map { getString(when (it) { "sources" -> R.string.addons_sources; "subtitles" -> R.string.addons_subtitles; else -> R.string.addons_catalogs }) }
        fun line(label: Int, values: List<String>) {
            if (values.isEmpty()) return
            s.body.addView(design.text(getString(label), TypeStyle.TitleSmall), design.lp(top = Space.MD))
            s.body.addView(design.text(values.joinToString(", "), TypeStyle.BodyMedium, p.onSurfaceVariant))
        }
        line(R.string.addons_gives, kinds)
        line(R.string.addons_types, a.strings("types"))
        line(R.string.addons_lists, a.strings("catalogs"))
        health(a)?.let { line(R.string.addons_health, listOf(it)) }
        a.text("configure")?.let { page ->
            s.body.addView(design.button(getString(R.string.addons_configure), ButtonKind.Tonal, Icon.OpenExternal) {
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(page))) }.onFailure { design.snackbar(it.text()) }
            }, design.lp(top = Space.LG))
            s.body.addView(design.text(getString(R.string.addons_configure_body), TypeStyle.BodySmall, p.onSurfaceVariant), design.lp(top = Space.XS))
        }
        s.body.addView(design.text(a.optString("url"), TypeStyle.BodySmall, p.onSurfaceVariant).apply { setTextIsSelectable(true) }, design.lp(top = Space.MD))
        val actions = design.row()
        fun act(label: String, kind: ButtonKind, path: String, extra: JSONObject.() -> Unit = {}) = actions.addView(design.button(label, kind, compact = true) {
            mediaCall("POST", "discover/addons/$path", body = JSONObject().put("url", a.getString("url")).apply(extra)) { r ->
                r.onSuccess { s.close(); draw(it) }.onFailure { e -> design.snackbar(e.text()) }
            }
        })
        act(getString(R.string.discover_up), ButtonKind.Tonal, "move") { put("up", true) }
        act(getString(R.string.discover_down), ButtonKind.Tonal, "move") { put("up", false) }
        act(getString(R.string.common_remove), ButtonKind.DangerText, "remove")
        s.body.addView(actions, design.lp(top = Space.LG))
        s.done(); s.show()
    }

    /** A link another app or an addon's page opened ("Install"): shown to the user, who decides. */
    private fun offerLink() {
        val link = intent?.data?.toString() ?: return
        intent.data = null
        addSheet(link)
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent) }

    private fun addSheet(link: String = "") {
        val s = design.sheet(getString(R.string.addons_add), getString(R.string.addons_add_body))
        val url = design.field(s.body, getString(R.string.discover_addon_link), link, hint = "https://…/manifest.json")
        s.body.addView(design.button(getString(R.string.addons_paste), ButtonKind.Text, Icon.Copy, compact = true) {
            val clip = getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text?.toString()
            if (!clip.isNullOrBlank()) url.edit.setText(clip.trim())
        }, design.lp(top = Space.SM))
        s.actions(getString(R.string.discover_add)) {
            url.error(null)
            val link = url.value.trim()
            if (link.isEmpty()) { url.error(getString(R.string.discover_addon_link_missing)); return@actions false }
            mediaCall("POST", "discover/addons", body = JSONObject().put("url", link)) { r ->
                r.onSuccess { draw(it); design.snackbar(getString(R.string.addons_added)) }.onFailure { e -> design.snackbar(e.text(), long = true) }
            }
            true
        }
        s.show()
    }
}
