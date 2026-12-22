package com.aurel.home

import android.graphics.BitmapFactory
import android.graphics.Bitmap
import android.util.LruCache
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.LinearLayout
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

/** Runs [work] off the UI thread and hands the result to [done] on it, unless the screen is already gone. */
fun <T> MobileActivity.background(work: () -> T, done: (Result<T>) -> Unit) {
    Thread {
        val r = runCatching(work)
        runOnUiThread { if (!isFinishing && !isDestroyed) done(r) }
    }.start()
}

/** One call of the media engine; [done] gets the answer or the error to show. */
fun MobileActivity.mediaCall(method: String, path: String, query: Map<String, String> = emptyMap(), body: JSONObject? = null,
                             done: (Result<JSONObject>) -> Unit) =
    background({ MediaHost.call(this, method, path, query, body) }, done)

fun Throwable.text(): String = message?.takeIf { it.isNotBlank() } ?: javaClass.simpleName

/** Posters and artwork from the addons, fetched in the background and kept in memory. */
object Posters {
    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val pool = Executors.newFixedThreadPool(6)

    fun load(url: String?, view: ImageView) {
        view.tag = url
        view.setImageDrawable(null)
        if (url.isNullOrEmpty() || !url.startsWith("http")) return
        cache.get(url)?.let { view.setImageBitmap(it); return }
        pool.execute {
            val bmp = runCatching {
                val bytes = Stremio.get(url, 8_000, 3 shl 20, cache = true)
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= 400) sample *= 2
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            }.getOrNull() ?: return@execute
            cache.put(url, bmp)
            view.post { if (view.tag == url) view.setImageBitmap(bmp) }
        }
    }
}

/** A rounded poster slot of [widthDp] by [heightDp] that fills itself from [url]. */
fun MobileUi.poster(url: String?, widthDp: Int, heightDp: Int): ImageView = ImageView(activity).apply {
    scaleType = ImageView.ScaleType.CENTER_CROP
    background = shape(p.surfaceHighest, Shape.MD)
    outlineProvider = ViewOutlineProvider.BACKGROUND
    clipToOutline = true
    layoutParams = LinearLayout.LayoutParams(dp(widthDp), dp(heightDp))
    contentDescription = null
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    Posters.load(url, this)
}

/** 1.5 GB, 820 MB. */
fun sizeText(bytes: Long): String = DownloadsCore.sizeText(bytes)

/** One poster in a grid: a title or a library item. */
class GridItem(val title: String, val sub: String?, val poster: String?, val badge: Icon? = null, val badgeText: String? = null, val onClick: () -> Unit)

/** Adds [items] to [parent] as rows of posters, each with its title under it: the first [page], and more as asked. */
fun MobileUi.posterGrid(parent: LinearLayout, items: List<GridItem>, page: Int = 90) {
    if (items.size > page + page / 3) {
        posterGrid(parent, items.take(page), page)
        val more = button(activity.getString(R.string.common_show_more, items.size - page), ButtonKind.Tonal, Icon.ChevronDown) {}
        more.setOnClickListener { parent.removeView(more); posterGrid(parent, items.drop(page), page) }
        parent.addView(more, lp(top = Space.LG))
        return
    }
    val total = minOf(activity.resources.displayMetrics.widthPixels, dp(720)) - dp(Space.GUTTER) * 2
    val gap = dp(Space.SM)
    // Three on a phone, more on a tablet or in landscape.
    val columns = maxOf(3, total / dp(150))
    val cell = (total - gap * (columns - 1)) / columns
    items.chunked(columns).forEach { chunk ->
        val row = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        for (i in 0 until columns) {
            val it = chunk.getOrNull(i)
            val lpCell = LinearLayout.LayoutParams(cell, -2).apply { if (i > 0) marginStart = gap }
            if (it == null) { row.addView(View(activity), lpCell); continue }
            val box = column().apply {
                isClickable = true; isFocusable = true
                contentDescription = listOfNotNull(it.title, it.sub, it.badgeText).joinToString(", ")
                role(this, "android.widget.Button")
                setOnClickListener { _ -> it.onClick() }
            }
            val art = poster(it.poster, 1, 1).apply { layoutParams = LinearLayout.LayoutParams(cell, cell * 3 / 2) }
            box.addView(if (it.badge == null) art else android.widget.FrameLayout(activity).apply {
                addView(art, android.widget.FrameLayout.LayoutParams(cell, cell * 3 / 2))
                addView(iconBadge(it.badge, sizeDp = 28), android.widget.FrameLayout.LayoutParams(dp(28), dp(28), android.view.Gravity.TOP or android.view.Gravity.END).apply { topMargin = dp(6); marginEnd = dp(6) })
            })
            box.addView(text(it.title, TypeStyle.BodySmall).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }, lp(top = Space.XS))
            it.sub?.let { sub -> box.addView(text(sub, TypeStyle.BodySmall, p.onSurfaceVariant).apply { maxLines = 1; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }) }
            row.addView(box, lpCell)
        }
        parent.addView(row, lp(top = Space.MD))
    }
}

/** The question asked every time a show is added: which episodes to monitor. [pick] gets the mode's key ("all", "future", "missing", "first", "none"). */
fun MobileUi.chooseMonitor(title: String, subtitle: String? = activity.getString(R.string.series_monitor_ask), pick: (String) -> Unit) {
    val modes = listOf("all" to (R.string.series_mode_all to R.string.series_mode_all_body), "future" to (R.string.series_mode_future to R.string.series_mode_future_body),
        "missing" to (R.string.series_mode_missing to R.string.series_mode_missing_body), "first" to (R.string.series_mode_first to R.string.series_mode_first_body),
        "none" to (R.string.series_mode_none to R.string.series_mode_none_body))
    choose(title, modes.map { activity.getString(it.second.first) to activity.getString(it.second.second) }, -1, subtitle) { i -> pick(modes[i].first) }
}

/** Asks which title is meant, by searching the addons: [pick] gets the chosen one. */
fun MobileUi.pickTitle(type: String, name: String, pick: (StremioCore.MetaPreview) -> Unit) {
    val screen = activity as MobileActivity
    val s = sheet(activity.getString(R.string.pick_title), activity.getString(R.string.pick_title_body))
    val field = field(s.body, activity.getString(R.string.lib_title), name)
    val results = column()
    fun search() {
        val q = field.value.trim(); if (q.isEmpty()) return
        results.removeAllViews(); results.addView(loading(activity.getString(R.string.discover_searching)))
        screen.mediaCall("GET", "discover/search", mapOf("q" to q, "type" to type)) { r ->
            results.removeAllViews()
            r.onFailure { results.addView(text(it.text(), TypeStyle.BodyMedium, p.error)) }
            r.onSuccess { o ->
                val list = StremioCore.parseMetas(JSONObject().put("metas", o.optJSONArray("results") ?: JSONArray())).filter { OrganizerCore.IMDB.matches(it.id) }.take(20)
                if (list.isEmpty()) { results.addView(text(activity.getString(R.string.discover_nothing, q), TypeStyle.BodyMedium, p.onSurfaceVariant)); return@onSuccess }
                val g = group(results)
                for (m in list) g.item(listRow(null, m.name, m.year?.toString(), Trailing.None) { s.close(); pick(m) }.view)
            }
        }
    }
    field.edit.setSingleLine(); field.edit.imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
    field.edit.setOnEditorActionListener { _, _, _ -> search(); true }
    s.body.addView(button(activity.getString(R.string.discover_search), ButtonKind.Tonal, Icon.Search) { search() }, lp(top = Space.SM))
    s.body.addView(results, lp(top = Space.SM))
    s.done(activity.getString(R.string.common_cancel)); s.show()
    search()
}

/** The state of a program Aurel runs, in words. */
fun android.content.Context.stateOf(d: Supervisor.Daemon): Pair<String, Tone> = when (d.state) {
    Supervisor.State.RUNNING -> getString(R.string.state_running) to Tone.Success
    Supervisor.State.STARTING -> getString(R.string.state_starting) to Tone.Primary
    Supervisor.State.STOPPED -> getString(R.string.state_stopped) to Tone.Neutral
    Supervisor.State.BACKOFF -> getString(R.string.state_retrying) to Tone.Error
}

/** Output of a program or a job, as it is. */
fun MobileUi.logBox(output: String) = text(output, TypeStyle.BodySmall, p.onSurfaceVariant).apply {
    typeface = android.graphics.Typeface.MONOSPACE; textSize = 11.5f; setTextIsSelectable(true)
    textDirection = View.TEXT_DIRECTION_LTR
    background = shape(p.surfaceHighest, Shape.MD)
    setPadding(dp(Space.MD), dp(Space.MD), dp(Space.MD), dp(Space.MD))
}
