package com.aurel.home

import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/** The programs Aurel runs inside Alpine: install, open, update, switch off and remove them. */
class AppsActivity : MobileActivity() {
    private lateinit var apps: Apps
    private lateinit var alpine: Alpine
    private lateinit var cfg: Config
    private val p get() = design.p

    private val cards = mutableListOf<Card>()
    private var subtitle: TextView? = null
    private lateinit var job: MobileUi.Banner
    private lateinit var jobProgress: LinearProgress
    private lateinit var updateAll: MobileUi.Banner
    private var errorSeen: String? = null

    private val ui = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() { refresh(); ui.postDelayed(this, 1000) }
    }

    private class Card(
        val app: AppDef, val pill: MobileUi.Pill, val notice: TextView, val progress: LinearProgress,
        val install: UiButton, val open: UiButton, val turnOn: UiButton, val update: UiButton, val manage: UiButton,
        var shown: String = "",
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val paths = Paths(this)
        apps = Apps(this, paths); alpine = Alpine(this, paths); cfg = Config(this)

        val page = design.page(null, getString(R.string.nav_apps), " ", back = true)
        subtitle = page.findViewWithTag("subtitle")
        design.topAction(Icon.Refresh, getString(R.string.apps_check)) { checkUpdates() }
        design.topAction(Icon.Logs, getString(R.string.apps_activity)) { activitySheet() }

        job = design.banner(Tone.Primary, Icon.Download, "", "", getString(R.string.lib_show)) { errorSeen = Jobs.error; activitySheet() }
        job.body.apply { typeface = Typeface.MONOSPACE; textSize = 12f; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }
        jobProgress = LinearProgress(this, p.alpha(p.onPrimaryContainer, 0.2f), p.onPrimaryContainer)
        job.view.addView(jobProgress, 1, design.lp(top = Space.MD, bottom = Space.XS))
        job.view.visibility = View.GONE
        page.addView(job.view)

        updateAll = design.banner(Tone.Primary, Icon.Download, "", "", getString(R.string.apps_update_all)) { confirmUpdateAll() }
        updateAll.view.visibility = View.GONE
        page.addView(updateAll.view)

        for (app in apps.catalog) page.addView(card(app))
        if (savedInstanceState == null) design.enter(page)
    }

    override fun onResumeUnlocked() {
        AppUpdates.maybeCheckAsync(this, force = false)
        ui.removeCallbacks(tick); ui.post(tick)
    }

    override fun onPause() { ui.removeCallbacks(tick); super.onPause() }

    private fun describe(app: AppDef) = when (app.id) {
        "jellyfin" -> getString(R.string.app_jellyfin)
        "qbittorrent" -> getString(R.string.app_qbittorrent)
        "aria2" -> getString(R.string.app_aria2)
        else -> app.description
    }

    private fun facts(app: AppDef) = listOfNotNull(app.size, ModuleResources.of(this, app.id)?.let { getString(R.string.apps_memory, it.ram) }, getString(R.string.apps_port, app.port)).joinToString(" · ")

    private fun card(app: AppDef): View {
        val box = design.card(padding = Space.LG)
        val head = design.row()
        head.addView(design.text(app.name, TypeStyle.TitleMedium).apply { isAccessibilityHeading = true }, design.lp(0, -2, 1f))
        val pill = design.pill()
        head.addView(pill.view, design.lp(-2, -2, start = Space.SM))
        box.addView(head)
        box.addView(design.text(describe(app), TypeStyle.BodyMedium, p.onSurfaceVariant), design.lp(top = Space.XS))
        box.addView(design.text(facts(app), TypeStyle.BodySmall, p.onSurfaceVariant), design.lp(top = Space.XS))
        val notice = design.text("", TypeStyle.BodySmall).apply {
            setPadding(design.dp(Space.MD), design.dp(Space.SM + 2), design.dp(Space.MD), design.dp(Space.SM + 2)); visibility = View.GONE
            setTextIsSelectable(true)
        }
        box.addView(notice, design.lp(top = Space.MD))
        val progress = LinearProgress(this, p.secondaryContainer, p.primary).apply { visibility = View.GONE }
        box.addView(progress, design.lp(top = Space.MD))

        val actions = design.row()
        val install = design.button(getString(R.string.apps_install), ButtonKind.Filled, compact = true) {
            ServerService.install(this, app)
            design.snackbar(getString(R.string.apps_installing, app.name))
        }
        val open = design.button(getString(R.string.apps_open), ButtonKind.Filled, compact = true) {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("http://127.0.0.1:${app.port}"))) }.onFailure { design.snackbar(getString(R.string.apps_no_browser)) }
        }
        val turnOn = design.button(getString(R.string.settings_turn_on), ButtonKind.Filled, compact = true) { setDisabled(app, false) }
        val update = design.button(getString(R.string.apps_update), ButtonKind.Tonal, compact = true) { confirmUpdate(app) }
        val manage = design.button(getString(R.string.apps_manage), ButtonKind.Outlined, compact = true) { manageSheet(app) }
        for (b in listOf(install, open, turnOn, update, manage)) actions.addView(b, design.lp(0, -2, 1f, start = Space.XXS, end = Space.XXS))
        box.addView(actions, design.lp(top = Space.SM))
        cards += Card(app, pill, notice, progress, install, open, turnOn, update, manage)
        return box
    }

    private fun refresh() {
        val busy = Jobs.running
        val running = ServerService.supervisor?.daemons.orEmpty().associateBy { it.spec.name }
        val outdated = mutableListOf<AppDef>()
        var checkFailed: String? = null
        for (c in cards) {
            val app = c.app; val installed = apps.isInstalled(app); val off = cfg.isDisabled(app.id); val d = running[app.id]
            val mine = busy && app.id in Jobs.apps
            val upd = if (installed) AppUpdates.statusFor(apps, alpine, app) else null
            if (upd?.eligible == true) outdated += app
            if (upd?.status == AppUpdatesCore.STATUS_ERROR) checkFailed = upd.error
            when {
                mine -> c.pill.set(getString(R.string.apps_working), Tone.Primary)
                !installed -> c.pill.set(getString(R.string.apps_not_installed), Tone.Neutral)
                off -> c.pill.set(getString(R.string.lib_off), Tone.Neutral)
                d == null -> c.pill.set(getString(R.string.apps_installed), Tone.Neutral)
                else -> stateOf(d).let { (text, tone) -> c.pill.set(text, tone) }
            }
            c.progress.setVisibleIfChanged(mine)
            // A crash loop is useless without its reason; some apps print something worth showing (a first password).
            val problem = if (installed && !off && d?.state == Supervisor.State.BACKOFF) d.lastError() else ""
            val message = problem.ifEmpty { if (installed && d != null) notice(app, d) else "" }
            c.notice.setVisibleIfChanged(message.isNotEmpty())
            if (message.isNotEmpty()) {
                c.notice.setTextIfChanged(message)
                val tone = if (problem.isNotEmpty()) Tone.Error else Tone.Primary
                if (c.notice.tag != tone) {
                    c.notice.tag = tone
                    c.notice.background = design.shape(design.containerOf(tone), Shape.MD)
                    c.notice.setTextColor(design.onContainerOf(tone))
                }
            }
            c.install.setVisibleIfChanged(!installed)
            c.open.setVisibleIfChanged(installed && !off && d?.state == Supervisor.State.RUNNING && app.openable)
            c.turnOn.setVisibleIfChanged(installed && off)
            c.update.setVisibleIfChanged(upd?.eligible == true)
            c.manage.setVisibleIfChanged(installed)
            for (b in listOf(c.install, c.turnOn, c.update, c.manage)) if (b.isEnabled == busy) b.isEnabled = !busy
        }
        subtitle?.setTextIfChanged(when {
            AppUpdates.checking -> getString(R.string.apps_checking)
            checkFailed != null -> getString(R.string.apps_check_failed, checkFailed)
            else -> getString(R.string.apps_count, apps.installed().size, cards.size)
        })
        updateAll.view.setVisibleIfChanged(!busy && outdated.size > 1)
        if (outdated.size > 1) updateAll.set(Tone.Primary, Icon.Download, getString(R.string.apps_updates_ready), outdated.joinToString { it.name })

        // The current (or last failed) job.
        val title = Jobs.title; val error = Jobs.error
        val last = Jobs.log.tail(1).firstOrNull()?.takeUnless { it.startsWith("──") }
        when {
            busy && title != null -> { job.set(Tone.Primary, Icon.Download, "$title…", last.orEmpty()); jobProgress.setVisibleIfChanged(true); job.view.setVisibleIfChanged(true) }
            !busy && error != null && error != errorSeen && title != null -> { job.set(Tone.Error, Icon.Alert, getString(R.string.apps_job_failed, title), error); jobProgress.setVisibleIfChanged(false); job.view.setVisibleIfChanged(true) }
            else -> job.view.setVisibleIfChanged(false)
        }
    }

    private fun setDisabled(app: AppDef, off: Boolean) {
        cfg.setDisabled(app.id, off)
        if (ServerService.running) ServerService.restart(this)
        design.snackbar(getString(if (off) R.string.apps_turned_off else R.string.apps_turned_on, app.name))
        refresh()
    }

    private fun checkUpdates() {
        if (Jobs.running) return design.snackbar(getString(R.string.apps_wait))
        design.snackbar(getString(if (AppUpdates.maybeCheckAsync(this, force = true)) R.string.apps_checking else R.string.apps_install_first))
        refresh()
    }

    private fun confirmUpdateAll() {
        val outdated = AppUpdates.eligibleApps(apps)
        if (Jobs.running || outdated.isEmpty()) return
        design.confirm(getString(R.string.apps_update_all), outdated.joinToString { it.name } + "\n" + getString(R.string.apps_update_body), getString(R.string.apps_update)) {
            ServerService.updateAll(this, outdated.map { it.id }); refresh()
        }
    }

    private fun confirmUpdate(app: AppDef) = design.confirm(getString(R.string.apps_update_ask, app.name), getString(R.string.apps_update_body), getString(R.string.apps_update)) {
        ServerService.update(this, app); refresh()
    }

    /** Less frequent and destructive actions for an installed app. */
    private fun manageSheet(app: AppDef) {
        val s = design.sheet(app.name, facts(app))
        val g = design.group(s.body)
        g.item(design.switchRow(Icon.Power, getString(R.string.apps_run), getString(R.string.apps_run_body), !cfg.isDisabled(app.id)) { on -> setDisabled(app, !on) }.view)
        val upd = AppUpdates.statusFor(apps, alpine, app)
        val version = when (upd?.status) {
            AppUpdatesCore.STATUS_OUTDATED -> listOfNotNull(upd.installedVersion, upd.availableVersion).joinToString(" → ")
            AppUpdatesCore.STATUS_CURRENT -> getString(R.string.apps_current, upd.installedVersion.orEmpty())
            AppUpdatesCore.STATUS_ERROR -> getString(R.string.apps_check_failed, upd.error.orEmpty())
            else -> upd?.installedVersion
        }
        g.item(design.listRow(Icon.Refresh, getString(R.string.apps_update), version, Trailing.None) { s.close(); confirmUpdate(app) }.also { it.setEnabled(!Jobs.running && upd?.status != AppUpdatesCore.STATUS_CURRENT) }.view)
        val danger = design.group(s.body)
        (danger.layoutParams as? LinearLayout.LayoutParams)?.topMargin = design.dp(Space.MD)
        danger.item(design.listRow(Icon.Undo, getString(R.string.apps_reset), getString(R.string.apps_reset_body), Trailing.None) {
            s.close()
            design.confirm(getString(R.string.apps_reset_ask, app.name), getString(R.string.apps_reset_confirm), getString(R.string.apps_reset), destructive = true) { ServerService.clearData(this, app); refresh() }
        }.also { it.setEnabled(!Jobs.running) }.view)
        danger.item(design.listRow(Icon.Trash, getString(R.string.common_remove), null, Trailing.None) {
            s.close()
            design.confirm(getString(R.string.lib_remove_title, app.name), getString(R.string.apps_remove_body), getString(R.string.common_remove), destructive = true, checks = listOf(getString(R.string.apps_remove_data))) { checked ->
                ServerService.uninstall(this, app, deleteData = checked[0]); refresh()
            }
        }.also { it.title.setTextColor(p.error); it.setEnabled(!Jobs.running) }.view)
        s.done(); s.show()
    }

    private fun activitySheet() {
        val title = getString(R.string.apps_activity)
        val s = design.sheet(title, Jobs.title)
        val output = Jobs.log.tail(80).joinToString("\n").ifEmpty { getString(R.string.home_no_activity) }
        s.body.addView(design.logBox(output), design.lp(top = Space.SM))
        s.body.addView(design.button(getString(R.string.common_copy), ButtonKind.Tonal, Icon.Copy) { design.copy(title, output, host = s.frame) }, design.lp(-2, -2, top = Space.MD))
        s.done(); s.show()
    }

    /** The app's notice (see [AppDef.noticePattern]) from its recent output, if any. */
    private fun notice(app: AppDef, d: Supervisor.Daemon): String {
        val found = app.noticePattern?.let { pattern -> d.log.tail(400).asReversed().firstNotNullOfOrNull { pattern.find(it) } }?.groupValues?.getOrNull(1) ?: return ""
        return if (app.id == "qbittorrent") getString(R.string.apps_qbit_login, found) else ""
    }
}
