package com.aurel.home

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.graphics.Color
import android.view.ViewGroup
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.Executors

/** The phone's landing screen: server state, vitals and services. */
class MainActivity : MobileActivity() {
    private lateinit var cfg: Config
    private val p get() = design.p

    // Hero
    private lateinit var hero: LinearLayout
    private lateinit var heroBg: GradientDrawable
    private lateinit var status: MobileUi.Pill
    private lateinit var phone: TextView
    private lateinit var summary: TextView
    private lateinit var toggle: UiButton
    private var heroOnline: Boolean? = null

    // Vitals
    private lateinit var heat: MobileUi.Banner
    private lateinit var battery: MobileUi.GaugeTile
    private lateinit var temperature: MobileUi.GaugeTile
    private lateinit var cpu: MobileUi.GaugeTile
    private lateinit var memory: MobileUi.GaugeTile
    private lateinit var storage: MobileUi.GaugeTile
    private lateinit var network: MobileUi.GaugeTile

    // Services
    private lateinit var services: MobileUi.GroupLayout
    private lateinit var servicesEmpty: View
    private val serviceRows = linkedMapOf<String, Pair<MobileUi.ListRow, MobileUi.Pill>>()

    private lateinit var steps: LinearLayout
    private lateinit var downloadsBanner: MobileUi.Banner
    private var downloadsTick = 0

    private val worker = Executors.newSingleThreadExecutor()
    @Volatile private var sampling = false
    private val ui = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            refresh()
            sampleVitals()
            if (downloadsTick++ % 2 == 0) sampleDownloads()
            ui.postDelayed(this, 2000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cfg = Config(this)
        Paths(this).ensure()
        runCatching { UpdateJobService.schedule(this) }
        val page = design.page(MainActivity::class.java, getString(R.string.nav_overview), maxWidth = 1040)
        page.addView(buildHero())

        steps = design.column(); page.addView(steps)

        heat = design.banner(Tone.Warning, Icon.Thermometer, getString(R.string.home_warm_title),
            getString(R.string.home_warm_body))
        heat.view.visibility = View.GONE
        page.addView(heat.view)

        downloadsBanner = design.banner(Tone.Primary, Icon.Download, getString(R.string.dl_title), null, getString(R.string.lib_show)) {
            startActivity(Intent(this, DownloadsActivity::class.java))
        }
        downloadsBanner.view.visibility = View.GONE
        page.addView(downloadsBanner.view, design.lp(top = Space.SM))

        page.addView(design.header(getString(R.string.home_vitals)))
        battery = design.gaugeTile(Icon.Battery, getString(R.string.home_battery))
        temperature = design.gaugeTile(Icon.Thermometer, getString(R.string.home_temperature))
        cpu = design.gaugeTile(Icon.Cpu, getString(R.string.home_cpu))
        memory = design.gaugeTile(Icon.Memory, getString(R.string.home_memory))
        storage = design.gaugeTile(Icon.Storage, getString(R.string.home_storage))
        network = design.gaugeTile(Icon.Network, getString(R.string.home_network), ring = false)
        design.grid(page, listOf(battery, temperature, cpu, memory, storage, network).map { it.view })

        services = design.group(page, getString(R.string.home_services))
        servicesEmpty = design.state(Icon.Server, getString(R.string.home_no_services),
            getString(R.string.home_no_services_body))
        servicesEmpty.layoutParams = design.lp()
        page.addView(servicesEmpty)
        val logs = design.group(page)
        logs.item(design.listRow(Icon.Logs, getString(R.string.home_service_logs), getString(R.string.home_service_logs_body)) { showLogs() }.view)
        (logs.layoutParams as LinearLayout.LayoutParams).topMargin = design.dp(Space.SM)

        if (savedInstanceState == null) design.enter(page)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        refresh()
    }

    /** A line on the Overview while something is downloading: how many and how fast. */
    private fun sampleDownloads() {
        if (!ServerService.active) { runOnUiThread { downloadsBanner.view.visibility = View.GONE }; return }
        worker.execute {
            val s = runCatching { MediaHost.engine(this).downloads.snapshot() }.getOrNull() ?: return@execute
            val n = s.items.count { it.state == DownloadsCore.State.ACTIVE || it.state == DownloadsCore.State.METADATA }
            runOnUiThread {
                val hold = MediaHost.engine(this).holdReason
                if (hold != null) { downloadsBanner.set(Tone.Warning, Icon.Pause, getString(holdText(hold)), null); downloadsBanner.view.visibility = View.VISIBLE }
                else if (n > 0) { downloadsBanner.set(Tone.Primary, Icon.Download, getString(R.string.dl_overview_card, n, DownloadsCore.speedText(s.down)), null); downloadsBanner.view.visibility = View.VISIBLE }
                else downloadsBanner.view.visibility = View.GONE
            }
        }
    }

    private fun buildHero(): LinearLayout {
        heroBg = design.shape(p.surfaceHigh, Shape.LG)
        hero = design.column().apply {
            background = heroBg
            setPadding(design.dp(Space.MD), design.dp(Space.MD), design.dp(Space.MD), design.dp(Space.MD))
            layoutParams = design.lp()
        }
        val state = design.column()
        val top = design.row()
        status = design.pill(getString(R.string.home_offline), Tone.Neutral)
        top.addView(status.view, design.lp(-2, -2))
        val name = runCatching { android.provider.Settings.Global.getString(contentResolver, android.provider.Settings.Global.DEVICE_NAME) }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}"
        phone = design.text(name, TypeStyle.BodySmall, p.onSurfaceVariant).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; tooltipText = name
            gravity = android.view.Gravity.END
        }
        top.addView(phone, design.lp(0, -2, 1f, start = Space.SM))
        state.addView(top)

        val control = design.row()
        summary = design.text("", TypeStyle.BodyMedium, p.onSurfaceVariant).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        control.addView(summary, design.lp(0, -2, 1f, end = Space.SM))
        toggle = design.button(getString(R.string.home_start_server), ButtonKind.Filled, Icon.Power, compact = true) { onToggle() }
        control.addView(toggle, design.lp(-2, -2))
        state.addView(control, design.lp(top = Space.XS))

        hero.addView(state)
        return hero
    }

    private fun onToggle() {
        if (ServerService.active) {
            design.confirm(getString(R.string.home_stop_title), getString(R.string.home_stop_body),
                getString(R.string.home_stop_server), destructive = true) {
                ServerService.stop(this); design.haptic(toggle, Haptic.Confirm)
                ui.postDelayed(::refresh, 300)
            }
        } else {
            design.haptic(toggle, Haptic.Confirm)
            ServerService.start(this); ui.postDelayed(::refresh, 300)
        }
    }

    private fun showLogs() {
        val daemons = ServerService.supervisor?.daemons.orEmpty()
        if (daemons.isEmpty()) { logSheet(getString(R.string.home_service_logs), null); return }
        val options = listOf(getString(R.string.home_logs_all) to null as String?) + daemons.map { serviceName(it.spec.name) to null }
        design.choose(getString(R.string.home_service_logs), options, -1, getString(R.string.home_logs_choose)) { index ->
            logSheet(options[index].first, if (index == 0) null else daemons[index - 1].spec.name)
        }
    }

    /** The recent output of [service], or of all services when null. */
    private fun logSheet(title: String, service: String?) {
        val daemons = ServerService.supervisor?.daemons.orEmpty().filter { service == null || it.spec.name == service }
        val output = daemons.flatMap { d -> d.log.tail(if (service == null) 40 else 120).map { if (service == null) "[${d.spec.name}] $it" else it } }
            .joinToString("\n").ifEmpty { getString(R.string.home_no_activity) }
        val s = design.sheet(title)
        s.body.addView(design.logBox(output), design.lp(top = Space.SM))
        val r = design.row()
        r.addView(design.button(getString(R.string.common_copy), ButtonKind.Tonal, Icon.Copy) { design.copy(getString(R.string.logs), output, host = s.frame) })
        s.body.addView(r, design.lp(top = Space.MD))
        s.done(); s.show()
    }

    private fun serviceSheet(name: String) {
        val d = ServerService.supervisor?.daemons?.firstOrNull { it.spec.name == name } ?: return
        val s = design.sheet(serviceName(name))
        val (label, tone) = stateOf(d)
        s.body.addView(design.pill(label, tone).view, design.lp(-2, -2, top = Space.XS))
        if (d.restarts > 0) s.body.addView(design.text(resources.getQuantityString(R.plurals.home_restarted_since, d.restarts, d.restarts),
            TypeStyle.BodyMedium, p.onSurfaceVariant), design.lp(top = Space.MD))
        s.body.addView(design.text(getString(R.string.home_recent_output), TypeStyle.TitleSmall), design.lp(top = Space.LG, bottom = Space.SM))
        s.body.addView(design.logBox(d.log.tail(60).joinToString("\n").ifEmpty { getString(R.string.home_no_output) }))
        s.actions(getString(R.string.common_restart), ButtonKind.Tonal, getString(R.string.common_close)) {
            ServerService.supervisor?.daemons?.firstOrNull { it.spec.name == name }?.restart()
            design.snackbar(getString(R.string.home_restarting, serviceName(name)))
            true
        }
        s.show()
    }

    /** What is left to do on a new phone, each step one tap away; gone once all is done or the user hides it. */
    private fun drawSteps() {
        if (cfg.stepsDone) { steps.removeAllViews(); return }
        background({
            val apps = Apps(this, Paths(this)); val have = apps.installed().map { it.id }.toSet()
            listOf("jellyfin" in have, "aria2" in have || "qbittorrent" in have, MediaHost.engine(this).hasSource(), Storage.hasAccess(this),
                getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(packageName))
        }) { r ->
            val done = r.getOrNull() ?: return@background
            steps.removeAllViews()
            if (done.all { it }) { cfg.stepsDone = true; return@background }
            val g = design.group(steps, getString(R.string.steps_title), getString(R.string.steps_body))
            val apps = { startActivity(Intent(this, AppsActivity::class.java)) }
            val rows = listOf(
                Triple(R.string.steps_jellyfin, R.string.steps_jellyfin_body, apps), Triple(R.string.steps_client, R.string.steps_client_body, apps),
                Triple(R.string.steps_addon, R.string.steps_addon_body) { startActivity(Intent(this, AddonsActivity::class.java)) },
                Triple(R.string.steps_files, R.string.steps_files_body) { Storage.requestAccess(this) },
                Triple(R.string.steps_battery, R.string.settings_battery_action) {
                    @android.annotation.SuppressLint("BatteryLife") // The server has to run with the screen off.
                    val ask = Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, android.net.Uri.parse("package:$packageName"))
                    runCatching { startActivity(ask) }.onFailure { design.snackbar(it.text()) }
                },
            )
            rows.forEachIndexed { i, (title, body, go) ->
                g.item(if (done[i]) design.listRow(Icon.Check, getString(title), null, Trailing.None).view else design.listRow(Icon.ChevronRight, getString(title), getString(body), Trailing.None) { go() }.view)
            }
            g.item(design.listRow(Icon.Close, getString(R.string.steps_hide), null, Trailing.None) { cfg.stepsDone = true; drawSteps() }.view)
        }
    }

    override fun onResumeUnlocked() {
        drawSteps()
        ui.removeCallbacks(tick); ui.post(tick)
    }

    override fun onPause() {
        ui.removeCallbacks(tick)
        super.onPause()
    }

    override fun onDestroy() { worker.shutdownNow(); super.onDestroy() }

    private fun refresh() {
        val sv = ServerService.supervisor
        val daemons = sv?.daemons.orEmpty()
        val online = sv != null
        val running = daemons.count { it.state == Supervisor.State.RUNNING }
        val trouble = daemons.count { it.state == Supervisor.State.BACKOFF }
        when {
            online && trouble > 0 -> status.set(getString(R.string.home_needs_attention), Tone.Warning)
            online -> status.set(getString(R.string.home_online), Tone.Success)
            ServerService.active -> status.set(getString(R.string.state_starting), Tone.Warning)
            else -> status.set(getString(R.string.home_offline), Tone.Neutral)
        }
        summary.setTextIfChanged(when {
            online && daemons.isEmpty() -> getString(R.string.home_summary_none)
            online -> getString(R.string.home_summary_running, running, daemons.size) + if (trouble > 0) " · " + getString(R.string.home_summary_retrying, trouble) else ""
            ServerService.active -> getString(R.string.home_summary_preparing)
            else -> getString(R.string.home_summary_off)
        })
        toggle.setTextIfChanged(if (ServerService.active) getString(R.string.home_stop_server) else getString(R.string.home_start_server))
        paintHero(ServerService.active)

        // Services: rebuild the rows only when the set of services changes.
        val names = daemons.map { it.spec.name }
        if (names != serviceRows.keys.toList()) {
            services.removeAllViews(); serviceRows.clear()
            for (d in daemons) {
                val row = design.listRow(Icon.Apps, serviceName(d.spec.name), null, Trailing.None) { serviceSheet(d.spec.name) }
                val pill = design.pill()
                row.end.addView(pill.view, design.lp(-2, -2, start = Space.SM))
                services.item(row.view)
                serviceRows[d.spec.name] = row to pill
            }
        }
        services.setVisibleIfChanged(daemons.isNotEmpty())
        servicesEmpty.setVisibleIfChanged(daemons.isEmpty())
        for (d in daemons) {
            val (row, pill) = serviceRows[d.spec.name] ?: continue
            val (label, tone) = stateOf(d)
            pill.set(label, tone)
            row.setSupporting(if (d.restarts > 0) resources.getQuantityString(R.plurals.home_restarts_short, d.restarts, d.restarts) else null)
        }
    }

    /** Colours the hero by server state: primary container when on, a neutral surface when off. */
    private fun paintHero(on: Boolean) {
        if (heroOnline == on) return
        val first = heroOnline == null
        heroOnline = on
        val bg = if (on) p.primaryContainer else p.surfaceHigh
        val soft = if (on) p.alpha(p.onPrimaryContainer, 0.8f) else p.onSurfaceVariant
        fun apply(b: Int, s: Int) {
            heroBg.setColor(b)
            summary.setTextColor(s); phone.setTextColor(s)
        }
        if (first) apply(bg, soft)
        else {
            val oldBg = if (!on) p.primaryContainer else p.surfaceHigh
            design.animateColor(oldBg, bg) { heroBg.setColor(it) }
            apply(bg, soft)
        }
        if (on) toggle.paint(p.onPrimaryContainer, p.primaryContainer) else toggle.paint(ButtonKind.Filled)
        toggle.icon = if (on) Icon.Stop else Icon.Power
    }

    private fun sampleVitals() {
        if (sampling) return
        sampling = true
        try {
            worker.execute {
                val dev = Device(this)
                val m = runCatching { Metrics.sample(this) }.getOrNull()
                runOnUiThread {
                    sampling = false
                    if (!isFinishing && !isDestroyed) showVitals(dev, m)
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) { sampling = false }
    }

    private fun showVitals(dev: Device, m: org.json.JSONObject?) {
        val pct = dev.batteryPercent
        battery.set(if (pct < 0) "—" else "$pct%", if (dev.charging) getString(R.string.home_charging) else getString(R.string.home_on_battery), if (pct < 0) 0f else pct / 100f,
            when { dev.charging -> Tone.Success; pct in 0..15 -> Tone.Error; pct in 16..30 -> Tone.Warning; else -> Tone.Primary },
            spoken = if (pct < 0) getString(R.string.common_unknown) else getString(R.string.home_battery_spoken, pct))
        val t = dev.batteryTempC
        val cpuTemp = m?.optDouble("cpuTemp")?.takeIf { !it.isNaN() }
        temperature.set(String.format(uiLocale, "%.0f °C", t), when {
            dev.hot -> getString(R.string.home_too_warm)
            cpuTemp != null -> getString(R.string.home_cpu_temperature, String.format(uiLocale, "%.0f", cpuTemp))
            else -> getString(R.string.home_battery)
        }, (t - 20f) / 30f, when { dev.hot -> Tone.Error; t >= 40f -> Tone.Warning; else -> Tone.Primary }, spoken = getString(R.string.home_temperature_spoken, String.format(uiLocale, "%.0f", t)))
        heat.view.setVisibleIfChanged(dev.hot)

        val load = m?.optDouble("cpu", 0.0) ?: 0.0
        val cores = m?.optInt("cores", Runtime.getRuntime().availableProcessors()) ?: Runtime.getRuntime().availableProcessors()
        cpu.set(String.format(uiLocale, "%.0f%%", load), getString(R.string.home_cores, cores), (load / 100).toFloat(), if (load >= 85) Tone.Warning else Tone.Primary,
            spoken = getString(R.string.home_load_spoken, String.format(uiLocale, "%.0f", load)))

        val ramUsed = 1f - dev.ramFreeMb.toFloat() / dev.ramTotalMb.coerceAtLeast(1)
        memory.set(gb(dev.ramFreeMb), getString(R.string.home_free_of, gb(dev.ramTotalMb, 0)), ramUsed, if (ramUsed >= 0.9f) Tone.Warning else Tone.Primary)
        val diskUsed = 1f - dev.storageFreeMb.toFloat() / dev.storageTotalMb.coerceAtLeast(1)
        storage.set(gb(dev.storageFreeMb), getString(R.string.home_free_of, gb(dev.storageTotalMb, 0)), diskUsed,
            when { diskUsed >= 0.95f -> Tone.Error; diskUsed >= 0.85f -> Tone.Warning; else -> Tone.Primary })
        val rx = m?.optLong("rxBps", 0) ?: 0
        val tx = m?.optLong("txBps", 0) ?: 0
        network.set("↓ ${rate(rx)}", "↑ ${rate(tx)}", null, Tone.Primary, spoken = getString(R.string.home_network_spoken, rate(rx), rate(tx)))
    }

    /** The language this screen is in, for numbers; services and logs keep the phone's own locale. */
    private val uiLocale get() = resources.configuration.locales[0]

    private fun gb(mb: Long, decimals: Int = 1) =
        if (decimals == 0) String.format(uiLocale, "%.0f GB", mb / 1024.0) else String.format(uiLocale, "%.1f GB", mb / 1024.0)

    private fun rate(bps: Long) = when {
        bps >= 1_000_000 -> String.format(uiLocale, "%.1f MB/s", bps / 1_000_000.0)
        bps >= 1_000 -> String.format(uiLocale, "%.0f KB/s", bps / 1_000.0)
        else -> "$bps B/s"
    }

    private val catalog by lazy { runCatching { Apps(this, Paths(this)).catalog }.getOrDefault(emptyList()) }

    /** What people call a service: app names from the catalog, not supervisor ids like "qbittorrent". */
    private fun serviceName(name: String): String {
        catalog.firstOrNull { it.id == name }?.let { return it.name }
        return name.replaceFirstChar { it.uppercase() }
    }
}
