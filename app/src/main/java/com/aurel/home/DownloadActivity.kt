package com.aurel.home

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.LinearLayout
import android.widget.TextView
import com.aurel.home.DownloadsCore.Item
import com.aurel.home.DownloadsCore.Kind
import com.aurel.home.DownloadsCore.State

/** One download in full: progress, numbers, queue position, speed limit, files to pick, trackers and sources. */
class DownloadActivity : MobileActivity() {
    private val p get() = design.p
    private val handler = Handler(Looper.getMainLooper())
    private val hub get() = MediaHost.engine(this).downloads

    private lateinit var client: String
    private lateinit var key: String
    private lateinit var body: LinearLayout
    private lateinit var heading: TextView
    private lateinit var percent: TextView
    private lateinit var meter: LinearMeter
    private lateinit var stateLine: TextView
    private lateinit var actions: LinearLayout
    private lateinit var stats: LinearLayout
    private lateinit var more: LinearLayout

    private var item: Item? = null
    private var details: DownloadHub.Details? = null
    private var running = false
    private var busy = false
    private var detailsAt = 0L
    private var shape = ""
    private val picked = mutableSetOf<Int>()
    private var pickedFor: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        client = intent.getStringExtra("client").orEmpty(); key = intent.getStringExtra("key").orEmpty()
        val page = design.page(null, getString(R.string.dl_details), back = true)
        body = page
        val card = design.card(CardKind.Filled, p.surfaceContainer)
        heading = design.text("", TypeStyle.TitleMedium).apply { maxLines = 3; setTextIsSelectable(true) }
        card.addView(heading)
        percent = design.text("0%", TypeStyle.DisplaySmall).apply { setPadding(0, design.dp(Space.SM), 0, 0) }
        card.addView(percent)
        meter = LinearMeter(this, p.surfaceHighest, p.primary)
        card.addView(meter, design.lp(-1, design.dp(8), top = Space.SM))
        stateLine = design.text("", TypeStyle.BodyMedium, p.onSurfaceVariant)
        card.addView(stateLine, design.lp(top = Space.SM))
        page.addView(card, design.lp(top = Space.XS))
        actions = design.column(); page.addView(actions, design.lp(top = Space.MD))
        stats = design.column(); page.addView(stats)
        more = design.column(); page.addView(more)
        if (savedInstanceState == null) design.enter(page)
    }

    override fun onResumeUnlocked() { running = true; poll() }

    override fun onPause() { running = false; handler.removeCallbacksAndMessages(null); super.onPause() }

    private fun poll() {
        if (!running || busy) return
        busy = true
        val wantDetails = System.currentTimeMillis() - detailsAt > 4000
        background({
            val me = hub.snapshot().items.firstOrNull { it.client == client && it.key == key }
            me to (if (me != null && wantDetails) runCatching { hub.details(me) }.getOrNull() else null)
        }) { r ->
            busy = false
            r.onSuccess { (me, d) ->
                if (me == null) { if (item == null || running) gone(); return@onSuccess }
                item = me
                if (d != null) { details = d; detailsAt = System.currentTimeMillis() }
                draw()
            }
            if (running) handler.postDelayed({ poll() }, if (item?.running == true) 1500 else 3500)
        }
    }

    private fun gone() {
        heading.text = getString(R.string.dl_gone); actions.removeAllViews(); stats.removeAllViews(); more.removeAllViews()
        running = false
    }

    private fun stateLabel(s: State) = getString(when (s) {
        State.ACTIVE -> R.string.dl_st_active; State.WAITING -> R.string.dl_st_waiting; State.PAUSED -> R.string.dl_st_paused
        State.CHECKING -> R.string.dl_st_checking; State.METADATA -> R.string.dl_st_metadata; State.SEEDING -> R.string.dl_st_seeding
        State.COMPLETE -> R.string.dl_st_complete; State.ERROR -> R.string.dl_st_error
    })

    private fun draw() {
        val i = item ?: return
        heading.setTextIfChanged(i.name.ifEmpty { i.key })
        percent.setTextIfChanged("${i.percent}%")
        meter.setColors(p.surfaceHighest, when (i.state) { State.ERROR -> p.error; State.COMPLETE, State.SEEDING -> p.success; State.PAUSED, State.WAITING -> p.outline; else -> p.primary })
        meter.setValue(i.fraction.toFloat())
        stateLine.setTextIfChanged(stateLabel(i.state) + (DownloadsCore.etaText(i.eta).takeIf { it.isNotEmpty() && i.state == State.ACTIVE }?.let { "  ·  $it" } ?: ""))
        // The buttons and the file list only change when the state or the files do, so touches are never lost to a redraw.
        val d = details
        val signature = "${i.state}|${i.kind}|${d?.files?.size}|${d?.trackers?.size}|${d?.sources?.size}|${i.link != null}"
        drawStats(i, d)
        if (signature != shape) {
            shape = signature
            drawActions(i)
            drawMore(i, d)
        } else d?.let { updateFiles(it) }
    }

    private fun drawStats(i: Item, d: DownloadHub.Details?) {
        stats.removeAllViews()
        val g = design.group(stats, null)
        fun line(icon: Icon, label: String, value: String?) { if (!value.isNullOrEmpty()) g.item(design.listRow(icon, label, null, Trailing.None, value = value).view) }
        line(Icon.Info, getString(R.string.dl_state), stateLabel(i.state))
        i.error?.takeIf { i.state == State.ERROR }?.let { line(Icon.Warning, getString(R.string.dl_error_label), it) }
        line(Icon.Storage, getString(R.string.dl_size), if (i.size > 0) DownloadsCore.sizeText(i.size) else null)
        line(Icon.Download, getString(R.string.dl_downloaded), DownloadsCore.sizeText(i.done))
        if (i.running) line(Icon.Bolt, getString(R.string.dl_speed), "↓ ${DownloadsCore.speedText(i.downSpeed)}  ↑ ${DownloadsCore.speedText(i.upSpeed)}")
        line(Icon.Clock, getString(R.string.dl_eta), DownloadsCore.etaText(i.eta).takeIf { i.state == State.ACTIVE })
        if (i.kind == Kind.TORRENT) {
            line(Icon.Nodes, getString(R.string.dl_connections_n), if (i.running) (d?.connections ?: i.connections).toString() else null)
            line(Icon.Network, getString(R.string.dl_seeds), if (i.running) (d?.seeds ?: i.seeders).toString() else null)
            if (i.uploaded > 0) line(Icon.Share, getString(R.string.dl_uploaded), "${DownloadsCore.sizeText(i.uploaded)}  (${String.format(java.util.Locale.ROOT, "%.2f", i.ratio)})")
        } else if (i.running) line(Icon.Network, getString(R.string.dl_connections_n), i.connections.toString())
        line(Icon.Folder, getString(R.string.dl_folder_label), i.dir.takeIf { it.isNotEmpty() })
        line(Icon.Cloud, getString(R.string.dl_state).let { if (i.kind == Kind.TORRENT) getString(R.string.dl_kind_torrent) else getString(R.string.dl_kind_http) }, if (i.client == "aria2") "aria2" else "qBittorrent")
    }

    private fun drawActions(i: Item) {
        actions.removeAllViews()
        val pausable = i.state == State.ACTIVE || i.state == State.WAITING || i.state == State.CHECKING || i.state == State.METADATA || i.state == State.SEEDING
        val r1 = design.row()
        if (i.state != State.COMPLETE && i.state != State.ERROR) {
            r1.addView(design.button(getString(if (pausable) R.string.dl_pause else R.string.dl_resume), ButtonKind.Filled, if (pausable) Icon.Pause else Icon.Play) {
                act { if (pausable) hub.pause(i) else hub.resume(i) }
            }, design.lp(0, -2, 1f, end = Space.SM))
        }
        if (i.state == State.ERROR) r1.addView(design.button(getString(R.string.dl_retry), ButtonKind.Filled, Icon.Refresh) { act { hub.retry(i); runOnUiThread { finish() } } }, design.lp(0, -2, 1f, end = Space.SM))
        if (i.state == State.PAUSED || i.state == State.WAITING) r1.addView(design.button(getString(R.string.dl_start_now), ButtonKind.Tonal, Icon.Bolt) { act { hub.startNow(i) } }, design.lp(0, -2, 1f, end = Space.SM))
        r1.addView(design.button(getString(R.string.dl_remove), ButtonKind.DangerText, Icon.Trash) { remove(i) }, design.lp(0, -2, 1f))
        actions.addView(r1)
        if (i.client == "qbittorrent") actions.addView(design.button(getString(R.string.dl_recheck), ButtonKind.Text, Icon.Refresh) { act { hub.recheck(i) } }, design.lp(top = Space.SM))
        if (i.finished) actions.addView(design.button(getString(R.string.dl_to_library), ButtonKind.Tonal, Icon.Video) {
            mediaCall("POST", "library/organize", body = org.json.JSONObject().put("dryRun", false)) { r ->
                r.onFailure { design.snackbar(it.text()) }.onSuccess { design.snackbar(getString(R.string.dl_to_library_started)) }
            }
        }, design.lp(top = Space.SM))
    }

    private val fileSwitches = mutableMapOf<Int, SwitchHolder>()
    private class SwitchHolder(val row: MobileUi.SwitchRow, val info: TextView?)
    private var applyButton: UiButton? = null

    private fun drawMore(i: Item, d: DownloadHub.Details?) {
        more.removeAllViews(); fileSwitches.clear()
        val queue = design.group(more, getString(R.string.dl_queue))
        if (i.state == State.WAITING || i.state == State.ACTIVE || i.state == State.PAUSED) {
            for ((label, to) in listOf(R.string.dl_move_top to DownloadHub.Move.TOP, R.string.dl_move_up to DownloadHub.Move.UP,
                R.string.dl_move_down to DownloadHub.Move.DOWN, R.string.dl_move_bottom to DownloadHub.Move.BOTTOM)) {
                queue.item(design.listRow(null, getString(label), null, Trailing.None) { act { hub.move(i, to) } }.view)
            }
        }
        val limit = design.listRow(Icon.Bolt, getString(R.string.dl_this_limit), null, value = d?.downLimit?.takeIf { it > 0 }?.let { DownloadsCore.speedText(it) } ?: getString(R.string.dl_no_limit)) { limitSheet(i, d?.downLimit ?: 0) }
        queue.item(limit.view)
        i.link?.let { link -> queue.item(design.listRow(Icon.Copy, getString(R.string.dl_copy_link), null, Trailing.None) { design.copy(getString(R.string.dl_links), link); design.snackbar(getString(R.string.dl_copied)) }.view) }

        if (d != null && d.files.size > 1) {
            if (pickedFor != i.id) { picked.clear(); picked += d.files.filter { it.selected }.map { it.index }; pickedFor = i.id }
            val fg = design.group(more, getString(R.string.dl_files), null)
            for (f in d.files.take(200)) {
                val s = design.switchRow(null, f.path.substringAfterLast('/'), "${DownloadsCore.sizeText(f.size)} · ${if (f.size > 0) (f.done * 100 / f.size).toInt() else 0}%", f.index in picked) { on ->
                    if (on) picked += f.index else picked -= f.index
                    applyButton?.visibility = android.view.View.VISIBLE
                }
                fileSwitches[f.index] = SwitchHolder(s, null)
                fg.item(s.row.view)
            }
            if (d.files.size > 200) more.addView(design.text(getString(R.string.dl_files_more, d.files.size - 200), TypeStyle.BodySmall, p.onSurfaceVariant), design.lp(top = Space.XS))
            applyButton = design.button(getString(R.string.dl_files_apply), ButtonKind.Tonal, Icon.Check) {
                val sel = picked.toSet(); val count = d.files.size
                act { hub.selectFiles(i, sel, count) }
                applyButton?.visibility = android.view.View.GONE
            }.apply { visibility = android.view.View.GONE }
            more.addView(applyButton, design.lp(top = Space.SM))
        }
        d?.trackers?.takeIf { it.isNotEmpty() }?.let { t ->
            val g = design.group(more, getString(R.string.dl_trackers))
            t.forEach { g.item(design.listRow(null, it.substringAfter("://").substringBefore('/'), it, Trailing.None).view) }
        }
        d?.sources?.takeIf { it.isNotEmpty() }?.let { t ->
            val g = design.group(more, getString(R.string.dl_sources))
            t.forEach { u -> g.item(design.listRow(null, DownloadsCore.displayName(u), u, Trailing.None) { design.copy(getString(R.string.dl_links), u); design.snackbar(getString(R.string.dl_copied)) }.view) }
        }
    }

    /** Keeps the file rows' progress current without rebuilding them under the user's finger. */
    private fun updateFiles(d: DownloadHub.Details) {
        for (f in d.files) fileSwitches[f.index]?.row?.row?.setSupporting("${DownloadsCore.sizeText(f.size)} · ${if (f.size > 0) (f.done * 100 / f.size).toInt() else 0}%")
    }

    private fun limitSheet(i: Item, current: Long) {
        val s = design.sheet(getString(R.string.dl_this_limit))
        val f = design.field(s.body, getString(R.string.dl_speed_limit), if (current <= 0) "" else if (current % (1 shl 20) == 0L) "${current shr 20}M" else "${current shr 10}K",
            supporting = getString(R.string.dl_speed_limit_hint))
        s.actions(getString(R.string.common_save)) {
            val r = DownloadsCore.parseRate(f.value) ?: run { f.error(getString(R.string.dl_bad_rate)); return@actions false }
            act { hub.setLimit(i, r) }
            detailsAt = 0; shape = ""
            true
        }
        s.show()
    }

    private fun remove(i: Item) {
        design.confirm(getString(R.string.dl_remove_title), i.name, getString(R.string.dl_remove), true, listOf(getString(R.string.dl_remove_files))) { checks ->
            background({ hub.remove(i, checks[0]) }) { r -> r.onFailure { design.snackbar(it.text()) }.onSuccess { finish() } }
        }
    }

    private fun act(work: () -> Unit) {
        background(work) { r ->
            r.onFailure { design.snackbar(it.text()) }
            detailsAt = 0; shape = ""; busy = false; poll()
        }
    }
}
