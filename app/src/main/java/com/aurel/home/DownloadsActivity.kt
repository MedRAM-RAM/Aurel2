package com.aurel.home

import android.app.Activity
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.aurel.home.DownloadsCore.Filter
import com.aurel.home.DownloadsCore.Item
import com.aurel.home.DownloadsCore.Kind
import com.aurel.home.DownloadsCore.State

/** The download manager: every torrent and direct download from aria2 and qBittorrent, live, with the controls to add and manage them. */
class DownloadsActivity : MobileActivity() {
    private val p get() = design.p
    private val handler = Handler(Looper.getMainLooper())
    private val hub get() = MediaHost.engine(this).downloads

    private lateinit var summary: TextView
    private lateinit var speeds: TextView
    private lateinit var notes: LinearLayout
    private lateinit var list: LinearLayout
    private lateinit var empty: LinearLayout
    private val rows = LinkedHashMap<String, Row>()

    private var all: List<Item> = emptyList()
    private var clients: List<DownloadHub.ClientInfo> = emptyList()
    private var loaded = false
    private var busy = false
    private var running = false
    private var filter = Filter.ALL
    private var sort = DownloadsCore.Sort.QUEUE
    private var query = ""
    private var down = 0L
    private var up = 0L

    private class Row(val id: String, val view: LinearLayout, val icon: IconView, val name: TextView, val meter: LinearMeter, val line: TextView,
                      val rate: TextView, val toggle: android.widget.FrameLayout, var item: Item)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = design.page(DownloadsActivity::class.java, getString(R.string.dl_title))
        design.topAction(Icon.Plus, getString(R.string.dl_add)) { addSheet() }
        design.topAction(Icon.Tune, getString(R.string.dl_more)) { menuSheet() }

        val card = design.card(CardKind.Filled, p.surfaceContainer)
        val top = design.row()
        val col = design.column()
        speeds = design.text("", TypeStyle.HeadlineSmall)
        summary = design.text("", TypeStyle.BodyMedium, p.onSurfaceVariant)
        col.addView(speeds); col.addView(summary)
        top.addView(col, design.lp(0, -2, 1f))
        top.addView(design.iconBadge(Icon.Download, p.primaryContainer, p.onPrimaryContainer, 48))
        card.addView(top)
        page.addView(card, design.lp(top = Space.XS))

        notes = design.column(); page.addView(notes, design.lp(top = Space.SM))

        val search = design.field(page, getString(R.string.dl_search), "")
        search.edit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { query = s?.toString().orEmpty(); render() }
        })
        val labels = listOf(R.string.dl_f_all, R.string.dl_f_active, R.string.dl_f_paused, R.string.dl_f_done, R.string.dl_f_failed).map(::getString)
        val seg = design.segmented(labels, 0) { filter = Filter.values()[it]; render() }
        page.addView(seg.view, design.lp(top = Space.MD, bottom = Space.SM))

        list = design.column(); page.addView(list)
        empty = design.column(); page.addView(empty)
        if (savedInstanceState == null) design.enter(page)
    }

    override fun onResumeUnlocked() {
        running = true
        poll()
        // Never enqueue something sent by another app without confirmation.
        if (intent.action == Intent.ACTION_SEND) {
            val shared = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
            intent.removeExtra(Intent.EXTRA_TEXT)
            if (shared.isNotBlank()) addSheet(shared)
        } else intent.data?.let { d ->
            intent.data = null
            if (d.scheme == "content" || d.scheme == "file") {
                design.confirm(getString(R.string.dl_add), getString(R.string.dl_confirm_file), getString(R.string.dl_add)) {
                    importUri(d, d.lastPathSegment.orEmpty())
                }
            } else addSheet(d.toString())
        }
    }

    override fun onPause() { running = false; handler.removeCallbacksAndMessages(null); super.onPause() }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    private fun poll() {
        if (!running || busy) return
        busy = true
        background({ hub.snapshot() }) { r ->
            busy = false
            r.onSuccess { s -> all = s.items; clients = s.clients; down = s.down; up = s.up; loaded = true; render() }
            r.onFailure { loaded = true; render() }
            if (running) handler.postDelayed({ poll() }, if (all.any { it.running }) 1500 else 3500)
        }
    }

    // --- drawing ------------------------------------------------------------------------------

    private fun render() {
        val t = DownloadsCore.totals(all)
        speeds.setTextIfChanged("↓ ${DownloadsCore.speedText(down)}   ↑ ${DownloadsCore.speedText(up)}")
        summary.setTextIfChanged(getString(R.string.dl_summary, t.active, t.waiting, t.stopped))
        drawNotes()
        val shown = DownloadsCore.sort(DownloadsCore.filter(all, filter, query), sort)
        val ids = shown.map { it.id }
        val keep = ids.toSet()
        val gone = rows.keys.filter { it !in keep }
        gone.forEach { rows.remove(it) }
        val current = (0 until list.childCount).mapNotNull { (list.getChildAt(it).tag as? String) }
        if (gone.isNotEmpty() || current != ids) {
            list.removeAllViews()
            for (i in shown) {
                val row = rows.getOrPut(i.id) { newRow(i) }
                list.addView(row.view, design.lp(top = Space.SM))
            }
        }
        for (i in shown) rows[i.id]?.let { bind(it, i) }
        drawEmpty(shown.isEmpty())
    }

    private fun drawNotes() {
        val engines = clients.filter { it.installed }
        val signature = clients.joinToString { "${it.id}${it.installed}${it.running}" } + loaded + MediaHost.instance?.engine?.holdReason
        if (notes.tag == signature) return
        notes.tag = signature
        notes.removeAllViews()
        if (!loaded) return
        MediaHost.instance?.engine?.holdReason?.let { why ->
            notes.addView(design.banner(Tone.Warning, Icon.Pause, getString(holdText(why)), null, getString(R.string.nav_settings)) {
                startActivity(MediaSettingsActivity.intent(this, MediaSettingsActivity.DOWNLOADS))
            }.view, design.lp(top = Space.XS))
        }
        for (c in engines.filter { !it.running }) {
            notes.addView(design.banner(Tone.Warning, Icon.Plug, getString(R.string.dl_engine_down, c.name)).view, design.lp(top = Space.XS))
        }
    }

    private fun drawEmpty(isEmpty: Boolean) {
        val noEngine = loaded && clients.isNotEmpty() && clients.none { it.installed }
        val signature = "$isEmpty$noEngine$loaded${all.isEmpty()}"
        if (empty.tag == signature) return
        empty.tag = signature
        empty.removeAllViews()
        if (!isEmpty) return
        when {
            !loaded -> empty.addView(design.loading(getString(R.string.dl_connecting)), design.lp(top = Space.LG))
            noEngine -> empty.addView(design.state(Icon.Download, getString(R.string.dl_no_engine), getString(R.string.dl_no_engine_body), getString(R.string.dl_install)) { installAria() }, design.lp(top = Space.LG))
            all.isEmpty() -> empty.addView(design.state(Icon.Download, getString(R.string.dl_empty), getString(R.string.dl_empty_body), getString(R.string.dl_add)) { addSheet() }, design.lp(top = Space.LG))
            else -> empty.addView(design.state(Icon.Search, getString(R.string.dl_empty_filter), "") , design.lp(top = Space.LG))
        }
    }

    private fun installAria() {
        val app = Apps(this, Paths(this)).catalog.firstOrNull { it.id == "aria2" } ?: return
        ServerService.install(this, app)
        design.snackbar(getString(R.string.dl_installing))
    }

    private fun newRow(i: Item): Row {
        val v = design.column().apply {
            background = design.ripple(design.shape(p.surfaceContainer, Shape.LG), design.shape(android.graphics.Color.WHITE, Shape.LG))
            setPadding(design.dp(Space.LG), design.dp(Space.MD), design.dp(Space.XS), design.dp(Space.MD))
            tag = i.id; isClickable = true; isFocusable = true
            design.role(this, "android.widget.Button")
        }
        val top = design.row()
        val icon = design.icon(Icon.Download, p.primary, 24)
        top.addView(icon, design.lp(design.dp(24), design.dp(24), end = Space.MD))
        val name = design.text("", TypeStyle.BodyLarge).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.MIDDLE }
        top.addView(name, design.lp(0, -2, 1f))
        val toggle = design.iconButton(Icon.Pause, getString(R.string.dl_pause)) {}
        top.addView(toggle)
        v.addView(top)
        val meter = LinearMeter(this, p.surfaceHighest, p.primary)
        v.addView(meter, design.lp(-1, design.dp(6), top = Space.SM, end = Space.MD))
        val line = design.text("", TypeStyle.BodySmall, p.onSurfaceVariant).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        v.addView(line, design.lp(top = Space.SM, end = Space.MD))
        val rate = design.text("", TypeStyle.BodySmall, p.onSurfaceVariant).apply { maxLines = 1 }
        v.addView(rate, design.lp(top = Space.XXS, end = Space.MD))
        val row = Row(i.id, v, icon, name, meter, line, rate, toggle, i)
        v.setOnClickListener { startActivity(Intent(this, DownloadActivity::class.java).putExtra("client", row.item.client).putExtra("key", row.item.key)) }
        v.setOnLongClickListener { quickSheet(row.item); true }
        return row
    }

    private fun stateLabel(s: State) = getString(when (s) {
        State.ACTIVE -> R.string.dl_st_active; State.WAITING -> R.string.dl_st_waiting; State.PAUSED -> R.string.dl_st_paused
        State.CHECKING -> R.string.dl_st_checking; State.METADATA -> R.string.dl_st_metadata; State.SEEDING -> R.string.dl_st_seeding
        State.COMPLETE -> R.string.dl_st_complete; State.ERROR -> R.string.dl_st_error
    })

    private fun bind(r: Row, i: Item) {
        r.item = i
        r.name.setTextIfChanged(i.name.ifEmpty { i.key })
        r.icon.setIcon(if (i.kind == Kind.TORRENT) Icon.Nodes else Icon.Cloud)
        r.icon.color = when (i.state) { State.ERROR -> p.error; State.COMPLETE, State.SEEDING -> p.success; State.PAUSED, State.WAITING -> p.onSurfaceVariant; else -> p.primary }
        r.meter.setColors(p.surfaceHighest, when (i.state) { State.ERROR -> p.error; State.COMPLETE, State.SEEDING -> p.success; State.PAUSED, State.WAITING -> p.outline; else -> p.primary })
        r.meter.setValue(i.fraction.toFloat())
        val sizeText = if (i.size > 0) getString(R.string.dl_of, DownloadsCore.sizeText(i.done), DownloadsCore.sizeText(i.size)) else DownloadsCore.sizeText(i.done)
        r.line.setTextIfChanged((if (i.state == State.ERROR && !i.error.isNullOrEmpty()) "${stateLabel(i.state)}: ${i.error}" else "${stateLabel(i.state)} · ${i.percent}%") + (if (i.state != State.ERROR) " · $sizeText" else ""))
        val speed = buildList {
            if (i.downSpeed > 0) add("↓ ${DownloadsCore.speedText(i.downSpeed)}")
            if (i.upSpeed > 0) add("↑ ${DownloadsCore.speedText(i.upSpeed)}")
            DownloadsCore.etaText(i.eta).takeIf { it.isNotEmpty() && i.state == State.ACTIVE }?.let { add(it) }
            if (i.kind == Kind.TORRENT && i.connections > 0 && i.running) add("${i.connections} ${getString(R.string.dl_connections_n).lowercase()}")
        }.joinToString("  ·  ")
        r.rate.setVisibleIfChanged(speed.isNotEmpty()); r.rate.setTextIfChanged(speed)
        val canToggle = i.state != State.COMPLETE && i.state != State.ERROR
        r.toggle.setVisibleIfChanged(canToggle)
        val pausable = i.state == State.ACTIVE || i.state == State.WAITING || i.state == State.CHECKING || i.state == State.METADATA || i.state == State.SEEDING
        (r.toggle.getChildAt(0) as? IconView)?.setIcon(if (pausable) Icon.Pause else Icon.Play)
        r.toggle.contentDescription = getString(if (pausable) R.string.dl_pause else R.string.dl_resume)
        r.toggle.setOnClickListener { act(i) { if (pausable) hub.pause(i) else hub.resume(i) } }
    }

    /** Runs one engine action off the UI thread, then refreshes. */
    private fun act(i: Item? = null, work: () -> Unit) {
        background(work) { r ->
            r.onFailure { design.snackbar(it.text()) }
            busy = false; poll()
        }
    }

    // --- sheets -------------------------------------------------------------------------------

    private fun quickSheet(i: Item) {
        val s = design.sheet(i.name.ifEmpty { i.key }, stateLabel(i.state))
        fun row(icon: Icon, label: String, destructive: Boolean = false, work: () -> Unit) =
            s.body.addView(design.listRow(icon, label, trailing = Trailing.None) { s.close(); work() }.view)
        if (i.state == State.PAUSED || i.state == State.WAITING) row(Icon.Play, getString(R.string.dl_start_now)) { act { hub.startNow(i) } }
        if (i.state == State.ERROR) row(Icon.Refresh, getString(R.string.dl_retry)) { act { hub.retry(i) } }
        row(Icon.Info, getString(R.string.dl_details)) { startActivity(Intent(this, DownloadActivity::class.java).putExtra("client", i.client).putExtra("key", i.key)) }
        i.link?.let { link -> row(Icon.Copy, getString(R.string.dl_copy_link)) { design.copy(getString(R.string.dl_links), link); design.snackbar(getString(R.string.dl_copied)) } }
        row(Icon.Trash, getString(R.string.dl_remove)) { confirmRemove(i) }
        s.show()
    }

    fun confirmRemove(i: Item) {
        design.confirm(getString(R.string.dl_remove_title), i.name, getString(R.string.dl_remove), true, listOf(getString(R.string.dl_remove_files))) { checks ->
            act { hub.remove(i, checks[0]) }
        }
    }

    private fun menuSheet() {
        val s = design.sheet(getString(R.string.dl_more))
        fun row(icon: Icon, label: String, supporting: String? = null, work: () -> Unit) =
            s.body.addView(design.listRow(icon, label, supporting, Trailing.None) { s.close(); work() }.view)
        row(Icon.Pause, getString(R.string.dl_pause_all)) { act { hub.pauseAll() } }
        row(Icon.Play, getString(R.string.dl_resume_all)) { act { hub.resumeAll() } }
        row(Icon.Check, getString(R.string.dl_clear), getString(R.string.dl_clear_body)) { act { hub.clearFinished(all) } }
        row(Icon.Tune, getString(R.string.dl_limits)) { limitsSheet() }
        row(Icon.Layers, getString(R.string.dl_sort), sortLabel(sort)) { sortSheet() }
        row(Icon.Video, getString(R.string.dl_to_library)) {
            mediaCall("POST", "library/organize", body = org.json.JSONObject().put("dryRun", false)) { r ->
                r.onFailure { design.snackbar(it.text()) }.onSuccess { design.snackbar(getString(R.string.dl_to_library_started)) }
            }
        }
        s.show()
    }

    private fun sortLabel(s: DownloadsCore.Sort) = getString(when (s) {
        DownloadsCore.Sort.QUEUE -> R.string.dl_sort_queue; DownloadsCore.Sort.NAME -> R.string.dl_sort_name; DownloadsCore.Sort.PROGRESS -> R.string.dl_sort_progress
        DownloadsCore.Sort.SIZE -> R.string.dl_sort_size; DownloadsCore.Sort.SPEED -> R.string.dl_sort_speed
    })

    private fun sortSheet() {
        val all = DownloadsCore.Sort.values().toList()
        design.choose(getString(R.string.dl_sort), all.map { sortLabel(it) to null }, all.indexOf(sort)) { sort = all[it]; render() }
    }

    private fun limitsSheet() {
        background({ hub.limits() }) { r ->
            val cur = r.getOrNull() ?: DownloadHub.Limits(0, 0, 3)
            val s = design.sheet(getString(R.string.dl_limits))
            val d = design.field(s.body, getString(R.string.dl_limit_down), rateText(cur.down), supporting = getString(R.string.dl_speed_limit_hint))
            val u = design.field(s.body, getString(R.string.dl_limit_up), rateText(cur.up))
            val c = design.field(s.body, getString(R.string.dl_concurrent), cur.concurrent.toString(), numeric = true)
            s.actions(getString(R.string.common_save)) {
                val dr = DownloadsCore.parseRate(d.value); val ur = DownloadsCore.parseRate(u.value)
                if (dr == null) { d.error(getString(R.string.dl_bad_rate)); return@actions false }
                if (ur == null) { u.error(getString(R.string.dl_bad_rate)); return@actions false }
                val limits = DownloadHub.Limits(dr, ur, c.value.toIntOrNull()?.coerceIn(1, 20) ?: 3)
                act { hub.setLimits(limits) }
                design.snackbar(getString(R.string.dl_saved))
                true
            }
            s.show()
        }
    }

    // --- adding -------------------------------------------------------------------------------

    private var pickedOptions: DownloadsCore.AddOptions = DownloadsCore.AddOptions()

    private fun rateText(bytes: Long) = if (bytes <= 0) "" else if (bytes % (1 shl 20) == 0L) "${bytes shr 20}M" else "${bytes shr 10}K"

    private fun addSheet(prefill: String? = null) {
        val s = design.sheet(getString(R.string.dl_add))
        val links = design.field(s.body, getString(R.string.dl_links), prefill.orEmpty(), multiline = true, supporting = getString(R.string.dl_links_help), mono = true)
        links.edit.minLines = 3; links.edit.gravity = android.view.Gravity.TOP
        val tools = design.row()
        tools.addView(design.button(getString(R.string.dl_paste), ButtonKind.Tonal, Icon.Paste, compact = true) {
            val text = getSystemService(ClipboardManager::class.java)?.primaryClip
                ?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()?.trim().orEmpty()
            if (text.isEmpty()) design.snackbar(getString(R.string.dl_paste_empty))
            else links.edit.append(if (links.value.isBlank()) text else "\n$text")
        }, design.lp(-2, -2, end = Space.SM))
        tools.addView(design.button(getString(R.string.dl_file), ButtonKind.Tonal, Icon.Folder, compact = true) { s.close(); pickFile() })
        s.body.addView(tools, design.lp(top = Space.MD))

        var dir = pickedOptions.dir
        var connections = pickedOptions.connections
        var paused = pickedOptions.paused
        val folders = DownloadsCore.FOLDERS
        val folderNames = listOf(R.string.dl_folder_auto, R.string.dl_folder_movies, R.string.dl_folder_series, R.string.dl_folder_downloads, R.string.dl_folder_files, R.string.dl_folder_music).map(::getString)
        val group = design.group(s.body, null)
        val folderRow = design.listRow(Icon.Folder, getString(R.string.dl_folder), null, value = folderNames[folders.indexOf(dir).coerceAtLeast(0)].substringBefore(" ("))
        group.item(folderRow.view)
        folderRow.view.setOnClickListener {
            design.choose(getString(R.string.dl_folder), folderNames.map { it to null }, folders.indexOf(dir).coerceAtLeast(0)) { dir = folders[it]; folderRow.setValue(folderNames[it].substringBefore(" (")) }
        }
        val connRow = design.listRow(Icon.Network, getString(R.string.dl_connections), null, value = connections.toString())
        group.item(connRow.view)
        connRow.view.setOnClickListener {
            val opts = listOf(1, 2, 4, 8, 16)
            design.choose(getString(R.string.dl_connections), opts.map { it.toString() to null }, opts.indexOf(connections).coerceAtLeast(0)) { connections = opts[it]; connRow.setValue(connections.toString()) }
        }
        val limit = design.field(s.body, getString(R.string.dl_speed_limit), rateText(pickedOptions.maxSpeed), supporting = getString(R.string.dl_speed_limit_hint))
        val group2 = design.group(s.body, null)
        (group2.layoutParams as? LinearLayout.LayoutParams)?.topMargin = design.dp(Space.LG)
        group2.item(design.switchRow(Icon.Pause, getString(R.string.dl_paused_start), getString(R.string.dl_paused_start_body), paused) { paused = it }.row.view)
        val advanced = design.column()
        val out = design.field(advanced, getString(R.string.dl_out), "")
        val referer = design.field(advanced, getString(R.string.dl_referer), "")
        val agent = design.field(advanced, getString(R.string.dl_user_agent), "")
        val cookie = design.field(advanced, getString(R.string.dl_cookie), "")
        val user = design.field(advanced, getString(R.string.dl_username), "")
        val pass = design.field(advanced, getString(R.string.dl_password), "", secret = true)
        val headers = design.field(advanced, getString(R.string.dl_headers), "", multiline = true, mono = true)
        advanced.visibility = View.GONE
        val adv = design.listRow(Icon.Settings, getString(R.string.dl_advanced), getString(R.string.dl_advanced_body))
        adv.view.setOnClickListener { advanced.visibility = if (advanced.visibility == View.GONE) View.VISIBLE else View.GONE }
        group2.item(adv.view)
        s.body.addView(advanced)

        s.actions(getString(R.string.dl_add)) {
            val parsed = DownloadsCore.parseLinks(links.value)
            if (parsed.links.isEmpty()) { links.error(getString(R.string.dl_no_links)); return@actions false }
            val rate = DownloadsCore.parseRate(limit.value)
            if (rate == null) { limit.error(getString(R.string.dl_bad_rate)); return@actions false }
            val options = DownloadsCore.AddOptions(dir, out.value, connections, rate, paused, referer.value, agent.value, cookie.value, user.value, pass.value, headers.value)
            pickedOptions = options.copy(out = "", referer = "", userAgent = "", cookie = "", user = "", password = "", headers = "")
            if (parsed.rejected.isNotEmpty()) design.snackbar(getString(R.string.dl_not_links, parsed.rejected.take(3).joinToString(" ")))
            background({ hub.add(parsed.links, options) }) { r -> reportAdd(r.getOrNull(), r.exceptionOrNull()) }
            true
        }
        s.show()
    }

    private fun reportAdd(res: DownloadHub.AddResult?, error: Throwable?) {
        when {
            error != null -> design.snackbar(error.text())
            res == null -> {}
            res.failed.isEmpty() -> design.snackbar(getString(R.string.dl_added_n, res.added), long = false)
            res.added == 0 -> design.snackbar(getString(R.string.dl_none_added, res.failed.joinToString("; ")), long = true)
            else -> design.snackbar(getString(R.string.dl_added_failed, res.added, res.failed.joinToString("; ")), long = true)
        }
        busy = false; poll()
    }

    private fun pickFile() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        @Suppress("DEPRECATION") startActivityForResult(i, PICK)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (requestCode != PICK || resultCode != Activity.RESULT_OK) return
        importUri(uri, uri.lastPathSegment.orEmpty())
    }

    /** A .torrent or .metalink file the user picked or opened from another app. */
    private fun importUri(uri: android.net.Uri, fallbackName: String) {
        val options = pickedOptions
        background({
            val name = runCatching {
                contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            }.getOrNull() ?: fallbackName
            val bytes = contentResolver.openInputStream(uri)?.use { ImportCore.read(it, 8 shl 20) }
                ?: error(getString(R.string.dl_bad_file))
            hub.addFile(name, bytes, options)
        }) { r -> reportAdd(r.getOrNull(), r.exceptionOrNull()) }
    }

    private companion object { const val PICK = 41 }
}
