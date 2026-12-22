package com.aurel.home

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import org.json.JSONObject
import java.util.Locale

/** Phone settings, grouped by topic; edits happen in bottom sheets and apply when saved. */
class SettingsActivity : MobileActivity() {
    private lateinit var cfg: Config
    private val p get() = design.p
    private val ui = Handler(Looper.getMainLooper())

    private lateinit var autostart: MobileUi.SwitchRow
    private lateinit var dns: MobileUi.ListRow
    private lateinit var lock: MobileUi.SwitchRow
    private lateinit var changePin: MobileUi.ListRow
    private var biometric: MobileUi.SwitchRow? = null
    private lateinit var lockAfter: MobileUi.ListRow
    private lateinit var background: MobileUi.ListRow
    private lateinit var backgroundPill: MobileUi.Pill

    /** Seconds before the app lock asks for the PIN again, in the order the sheet shows them. */
    private val lockTimes = listOf(0, 60, 300, 900)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cfg = Config(this)
        val page = design.page(SettingsActivity::class.java, getString(R.string.nav_settings))
        if (intent.getBooleanExtra("updates", false)) page.post { updateSheet() }

        fun open(g: MobileUi.GroupLayout, icon: Icon, title: Int, body: Int, to: Intent) = g.item(design.listRow(icon, getString(title), getString(body)) { startActivity(to) }.view)
        val media = design.group(page, getString(R.string.settings_media))
        for ((icon, section, body) in listOf(
            Triple(Icon.Video, MediaSettingsActivity.QUALITY, R.string.set_quality_body), Triple(Icon.Folder, MediaSettingsActivity.LIBRARY, R.string.set_library_body),
            Triple(Icon.Download, MediaSettingsActivity.DOWNLOADS, R.string.set_downloads_body), Triple(Icon.Globe, MediaSettingsActivity.SUBTITLES, R.string.set_subtitles_body),
            Triple(Icon.Play, MediaSettingsActivity.DEVICES, R.string.set_devices_body),
        )) open(media, icon, MediaSettingsActivity.titleOf(section), body, MediaSettingsActivity.intent(this, section))

        val sources = design.group(page, getString(R.string.settings_services))
        open(sources, Icon.Plug, R.string.addons_title, R.string.settings_addons_body, Intent(this, AddonsActivity::class.java))
        open(sources, Icon.Heart, R.string.trakt_title, R.string.settings_trakt_body, Intent(this, TraktActivity::class.java))
        open(sources, Icon.Apps, R.string.nav_apps, R.string.settings_apps_body, Intent(this, AppsActivity::class.java))

        // Display
        val look = design.group(page, getString(R.string.settings_display))
        look.item(design.listRow(Icon.Globe, getString(R.string.settings_language),
            getString(R.string.settings_language_body), value = languageName(cfg.language)) {
            val values = LocaleCore.offered
            val follows = if (LocaleCore.pinned(cfg.language)) null else
                getString(R.string.settings_language_follows, languageName(LocaleCore.effective(cfg.language, Locale.getDefault())))
            design.choose(getString(R.string.settings_language), values.map { languageName(it) to null },
                values.indexOf(cfg.language), follows) { i ->
                cfg.language = values[i]
                ui.postDelayed({ recreate() }, 180)
            }
        }.view)
        look.item(design.column().apply {
            setPadding(design.dp(Space.MD), design.dp(Space.SM), design.dp(Space.MD), design.dp(Space.SM))
            val head = design.row()
            head.addView(design.iconBadge(Icon.Contrast, sizeDp = 32), design.lp(design.dp(32), design.dp(32), end = Space.MD))
            val words = design.column()
            words.addView(design.text(getString(R.string.settings_theme), TypeStyle.BodyLarge))
            words.addView(design.text(getString(R.string.settings_theme_body), TypeStyle.BodyMedium, p.onSurfaceVariant))
            head.addView(words, design.lp(0, -2, 1f))
            addView(head)
            val values = listOf("system", "light", "dark", "oled")
            addView(design.segmented(listOf(getString(R.string.settings_theme_auto), getString(R.string.settings_theme_light),
                getString(R.string.settings_theme_dark), getString(R.string.settings_theme_oled)), values.indexOf(cfg.appearance).coerceAtLeast(0)) { i ->
                cfg.appearance = values[i]; ui.postDelayed({ recreate() }, 180)
            }.view, design.lp(top = Space.SM))
        })
        if (Palette.dynamicAvailable()) look.item(design.switchRow(Icon.Swatch, getString(R.string.settings_wallpaper), getString(R.string.settings_wallpaper_body), cfg.dynamicColor) {
            cfg.dynamicColor = it; ui.postDelayed({ recreate() }, 250)
        }.view)

        // The server on this phone: when it runs, what Android lets it do
        val phone = design.group(page, getString(R.string.settings_server))
        autostart = design.switchRow(Icon.Power, getString(R.string.settings_start_on_boot), getString(R.string.settings_start_on_boot_body), cfg.autostart) { cfg.autostart = it }
        phone.item(autostart.view)
        background = design.listRow(Icon.Bolt, getString(R.string.settings_background), "") {
            val pm = getSystemService(PowerManager::class.java)
            val intent = if (pm.isIgnoringBatteryOptimizations(packageName)) Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                else Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
            systemSettings(intent)
        }
        backgroundPill = design.pill()
        background.end.addView(backgroundPill.view, 0, design.lp(-2, -2, start = Space.SM))
        phone.item(background.view)
        phone.item(design.listRow(Icon.Bell, getString(R.string.settings_permissions), getString(R.string.settings_permissions_body), Trailing.External) {
            systemSettings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }.view)
        phone.item(design.listRow(Icon.Folder, getString(R.string.settings_storage), getString(R.string.settings_storage_body), Trailing.External) { Storage.requestAccess(this) }.view)
        if (Build.VERSION.SDK_INT >= 31) phone.item(design.listRow(Icon.Info, getString(R.string.settings_phantom), getString(R.string.settings_phantom_body)) {
            val s = design.sheet(getString(R.string.settings_phantom), getString(R.string.settings_phantom_sheet_body))
            s.body.addView(design.text(getString(R.string.phantom_tip), TypeStyle.BodyMedium, p.onSurfaceVariant).apply {
                setTextIsSelectable(true); background = design.shape(p.surfaceHighest, Shape.MD)
                setPadding(design.dp(Space.MD), design.dp(Space.MD), design.dp(Space.MD), design.dp(Space.MD))
            }, design.lp(top = Space.SM))
            s.done(); s.show()
        }.view)
        dns = design.listRow(Icon.Server, getString(R.string.settings_dns), getString(R.string.settings_dns_body)) { editDns() }
        phone.item(dns.view)

        // App lock
        val security = design.group(page, getString(R.string.settings_app_lock), getString(R.string.settings_app_lock_body))
        lock = design.switchRow(Icon.Lock, getString(R.string.settings_pin_lock), getString(R.string.settings_pin_lock_body), AppLock.enabled(this)) { on -> if (on) setPin(change = false) else removePin() }
        security.item(lock.view)
        changePin = design.listRow(Icon.Key, getString(R.string.settings_change_pin), null) { setPin(change = true) }
        security.item(changePin.view)
        if (AppLock.biometricAvailable(this)) {
            biometric = design.switchRow(Icon.Fingerprint, getString(R.string.settings_biometric), getString(R.string.settings_biometric_body), AppLock.biometricEnabled(this)) {
                AppLock.setBiometricEnabled(this, it)
            }.also { security.item(it.view) }
        }
        lockAfter = design.listRow(Icon.Clock, getString(R.string.settings_lock_after), getString(R.string.settings_lock_after_body)) {
            val current = lockTimes.indexOf(AppLock.timeoutSeconds(this))
            design.choose(getString(R.string.settings_lock_after), lockTimes.map { lockLabel(it) to null }, current) { i ->
                AppLock.setTimeoutSeconds(this, lockTimes[i]); bind()
            }
        }
        security.item(lockAfter.view)

        // Backup
        val backup = design.group(page, getString(R.string.backup_title))
        backup.item(design.listRow(Icon.Download, getString(R.string.backup_save), getString(R.string.backup_save_body)) {
            @Suppress("DEPRECATION") startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/json").putExtra(Intent.EXTRA_TITLE, "aurel-backup.json"), BACKUP_SAVE)
        }.view)
        backup.item(design.listRow(Icon.Undo, getString(R.string.backup_restore), getString(R.string.backup_restore_body)) {
            @Suppress("DEPRECATION") startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), BACKUP_RESTORE)
        }.view)

        // About
        val about = design.group(page, getString(R.string.settings_about))
        about.item(design.listRow(Icon.Download, getString(R.string.settings_updates), getString(R.string.settings_updates_body)) { updateSheet() }.view)
        for ((idea, label) in listOf(true to R.string.feedback_idea, false to R.string.feedback_problem))
            about.item(design.listRow(if (idea) Icon.Chat else Icon.Flag, getString(label), getString(R.string.feedback_body), Trailing.External) { sendFeedback(idea) }.view)
        val version = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
        page.addView(design.text(getString(R.string.settings_version, version), TypeStyle.BodySmall, p.onSurfaceVariant).apply {
            gravity = android.view.Gravity.CENTER
        }, design.lp(top = Space.MD))

        bind()
        if (savedInstanceState == null) design.enter(page)
    }

    override fun onResumeUnlocked() = bind()

    /** Shows the current values; settings can change elsewhere too. */
    private fun bind() {
        autostart.set(cfg.autostart, animate = false)
        dns.setValue(cfg.appsDns.ifEmpty { getString(R.string.settings_automatic) })

        val locked = AppLock.enabled(this)
        lock.set(locked, animate = false)
        changePin.setVisible(locked)
        lockAfter.setVisible(locked)
        lockAfter.setValue(lockValue(AppLock.timeoutSeconds(this)))
        biometric?.let { it.row.setVisible(locked); it.set(AppLock.biometricEnabled(this), animate = false) }

        val allowed = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        background.setSupporting(if (allowed) getString(R.string.settings_battery_ok) else getString(R.string.settings_battery_action))
        backgroundPill.set(if (allowed) getString(R.string.settings_allowed) else getString(R.string.settings_action_needed), if (allowed) Tone.Success else Tone.Warning)
    }

    /** A language preference as the label shown in Settings. */
    private fun languageName(pref: String): String = when (LocaleCore.normalize(pref)) {
        LocaleCore.ENGLISH -> getString(R.string.settings_language_english)
        LocaleCore.ARABIC -> getString(R.string.settings_language_arabic)
        else -> getString(R.string.settings_language_system)
    }

    /** "Immediately" or "After 5 minutes", for the lock-after sheet. */
    private fun lockLabel(seconds: Int): String {
        if (seconds == 0) return getString(R.string.settings_lock_immediately)
        val minutes = seconds / 60
        return resources.getQuantityString(R.plurals.settings_lock_after_minutes, minutes, minutes)
    }

    /** The compact value shown on the lock-after row. */
    private fun lockValue(seconds: Int): String = when {
        seconds == 0 -> getString(R.string.settings_lock_immediately)
        seconds % 60 == 0 -> getString(R.string.settings_lock_minutes_value, seconds / 60)
        else -> getString(R.string.settings_lock_seconds_value, seconds)
    }

    private fun systemSettings(intent: Intent) {
        try { startActivity(intent) } catch (_: android.content.ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
    }

    /** A bottom sheet with fields; [save] returns true when the input was valid and applied. */
    private fun editor(title: String, subtitle: String?, action: String = getString(R.string.common_save), build: (MobileUi.Sheet) -> (() -> Boolean)) {
        val s = design.sheet(title, subtitle)
        val save = build(s)
        s.actions(action) { save() }
        s.show()
    }

    // --- services ---------------------------------------------------------------------------

    private fun editDns() = editor(getString(R.string.settings_dns),
        getString(R.string.settings_dns_sheet_body)) { s ->
        val field = design.field(s.body, getString(R.string.settings_dns_servers), cfg.appsDns, hint = getString(R.string.settings_automatic),
            supporting = getString(R.string.settings_dns_support))
        val presets = FlowLayout(this, design.dp(Space.SM), 0)
        listOf("Cloudflare" to "1.1.1.1, 1.0.0.1", "Google" to "8.8.8.8, 8.8.4.4", "Quad9" to "9.9.9.9, 149.112.112.112", getString(R.string.settings_automatic) to "").forEach { (name, value) ->
            presets.addView(design.chip(name, if (value.isEmpty()) Icon.Refresh else Icon.Server) { field.edit.setText(value); field.error(null) })
        }
        s.body.addView(presets, design.lp(top = Space.SM))
        val save: () -> Boolean = save@{
            field.error(null)
            val list = DnsConfig.parseCustom(field.value) ?: run { field.error(getString(R.string.settings_dns_error)); return@save false }
            cfg.appsDns = list.joinToString(", ")
            val ctx = applicationContext
            Thread({ runCatching { Alpine(ctx, Paths(ctx)).refresh() } }, "dns").start()
            design.snackbar(if (list.isEmpty()) getString(R.string.settings_dns_auto_saved) else getString(R.string.settings_dns_saved, cfg.appsDns))
            bind(); true
        }
        save
    }

    // --- app lock ---------------------------------------------------------------------------

    private fun setPin(change: Boolean) {
        val s = design.sheet(if (change) getString(R.string.settings_change_pin) else getString(R.string.settings_set_pin), getString(R.string.settings_pin_sheet_body))
        val current = if (change) design.field(s.body, getString(R.string.settings_current_pin), "", secret = true, numeric = true) else null
        val pin = design.field(s.body, getString(R.string.settings_new_pin), "", secret = true, numeric = true)
        val again = design.field(s.body, getString(R.string.settings_confirm_pin), "", secret = true, numeric = true)
        var done = false
        s.actions(if (change) getString(R.string.settings_change_pin) else getString(R.string.settings_turn_on)) {
            listOfNotNull(current, pin, again).forEach { it.error(null) }
            val wait = AppLock.waitMs(this)
            when {
                current != null && wait > 0 -> { current.error(getString(R.string.settings_pin_wait, (wait + 999) / 1000)); false }
                current != null && !AppLock.tryPin(this, current.value) -> { current.error(getString(R.string.settings_wrong_pin)); current.edit.setText(""); false }
                !AppLockCore.validPin(pin.value) -> { pin.error(getString(R.string.settings_pin_format)); false }
                pin.value != again.value -> { again.error(getString(R.string.settings_pin_mismatch)); again.edit.setText(""); false }
                else -> {
                    AppLock.setPin(this, pin.value)
                    done = true
                    design.snackbar(if (change) getString(R.string.settings_pin_changed) else getString(R.string.settings_app_lock_on))
                    true
                }
            }
        }
        s.onClosed = { bind(); if (!done && !change) lock.set(false) }
        s.show()
    }

    private fun removePin() {
        val s = design.sheet(getString(R.string.settings_lock_off_title), getString(R.string.settings_lock_off_body))
        val pin = design.field(s.body, getString(R.string.settings_pin), "", secret = true, numeric = true)
        s.actions(getString(R.string.settings_turn_off), ButtonKind.Danger) {
            pin.error(null)
            val wait = AppLock.waitMs(this)
            when {
                wait > 0 -> { pin.error(getString(R.string.settings_pin_wait, (wait + 999) / 1000)); false }
                !AppLock.tryPin(this, pin.value) -> { pin.error(getString(R.string.settings_wrong_pin)); pin.edit.setText(""); false }
                else -> { AppLock.clearPin(this); design.snackbar(getString(R.string.settings_app_lock_off)); true }
            }
        }
        s.onClosed = { bind() }
        s.show()
    }

    // --- updates ----------------------------------------------------------------------------

    private fun updateSheet() {
        val s = design.sheet(getString(R.string.settings_updates))
        val line = design.text(getString(R.string.update_checking), TypeStyle.BodyLarge, p.onSurfaceVariant)
        s.body.addView(line, design.lp(top = Space.XS))
        val progress = LinearProgress(this, p.alpha(p.primary, 0.2f), p.primary).apply { visibility = View.GONE }
        s.body.addView(progress, design.lp(top = Space.MD))
        val actions = FlowLayout(this, design.dp(Space.SM), design.dp(Space.XS))
        s.body.addView(actions, design.lp(top = Space.LG))
        val modes = listOf("off", "wifi", "any")
        val modeNames = listOf(R.string.update_auto_off, R.string.update_auto_wifi, R.string.update_auto_any).map(::getString)
        val auto = design.listRow(Icon.Download, getString(R.string.update_auto), getString(R.string.update_auto_body), value = modeNames[modes.indexOf(cfg.autoUpdate)])
        auto.view.setOnClickListener {
            design.choose(getString(R.string.update_auto), modeNames.map { it to null }, modes.indexOf(cfg.autoUpdate)) { i ->
                cfg.autoUpdate = modes[i]; UpdateJobService.schedule(this); auto.value.text = modeNames[i]; auto.value.visibility = View.VISIBLE
                if (modes[i] != "off") Thread { runCatching { Updater.autoDownload(applicationContext) } }.start()
            }
        }
        auto.view.isClickable = true
        s.body.addView(auto.view, design.lp(top = Space.LG))
        val notes = design.text("", TypeStyle.BodyMedium, p.onSurfaceVariant).apply { visibility = View.GONE }
        s.body.addView(notes, design.lp(top = Space.LG))
        var open = true
        s.onClosed = { open = false; pollNow = {} }
        s.done(); s.show()

        var previousActions: Triple<Boolean, Boolean, Boolean>? = null
        fun show(u: org.json.JSONObject) {
            val latest = u.optJSONObject("latest")
            val state = u.optString("state")
            val details = if (latest != null && u.optBoolean("available")) {
                val size = DownloadsCore.sizeText(latest.optLong("size"))
                listOf(getString(R.string.update_package, size), latest.optString("notes")).filter { it.isNotBlank() }.joinToString("\n\n")
            } else ""
            if (notes.text.toString() != details) notes.text = details
            notes.visibility = if (details.isBlank()) View.GONE else View.VISIBLE
            val installing = state == "staging" || state == "downloading" || state == "installing" || state == "confirm"
            progress.visibility = if (state == "downloading") View.VISIBLE else View.GONE
            if (state == "downloading" && u.optLong("total") > 0) progress.fraction = u.optLong("done").toFloat() / u.optLong("total")
            line.text = when {
                state == "staging" -> getString(R.string.update_staging)
                state == "downloading" -> getString(R.string.update_downloading, u.optLong("done") / 1_048_576)
                state == "installing" -> getString(R.string.update_installing)
                state == "confirm" -> getString(R.string.update_confirm)
                u.optString("error").isNotEmpty() && !u.isNull("error") -> u.optString("error")
                !u.isNull("checkError") -> u.optString("checkError")
                u.optBoolean("available") && !u.isNull("staged") -> getString(R.string.update_downloaded, latest?.optString("version").orEmpty())
                u.optBoolean("available") -> getString(R.string.update_available, latest?.optString("version").orEmpty(), u.optString("version"))
                else -> getString(R.string.update_current, u.optString("version"))
            }
            val actionState = Triple(installing, u.optBoolean("available"), u.isNull("staged"))
            if (actionState == previousActions) return
            previousActions = actionState
            actions.removeAllViews()
            if (!installing && u.optBoolean("available")) actions.addView(design.button(getString(if (u.isNull("staged")) R.string.update_install else R.string.update_install_ready), ButtonKind.Filled, Icon.Download) {
                Thread { val err = Updater.installLatest(applicationContext); runOnUiThread { err?.let { design.snackbar(it) } } }.start()
            })
            if (!installing) actions.addView(design.button(getString(R.string.update_check), ButtonKind.Text, Icon.Refresh) { poll(true) })
        }
        fun loop() {
            if (!open || isFinishing || isDestroyed) return
            Thread {
                val u = runCatching { Updater.json(this, false) }.getOrNull()
                runOnUiThread { if (u != null && open) show(u); ui.postDelayed({ loop() }, 1000) }
            }.start()
        }
        pollNow = { force ->
            Thread {
                val u = runCatching { Updater.json(this, force) }.getOrNull()
                runOnUiThread { if (u != null && open) show(u) }
            }.start()
        }
        loop()
    }

    private var pollNow: (Boolean) -> Unit = {}
    private fun poll(force: Boolean) = pollNow(force)

    override fun onDestroy() { ui.removeCallbacksAndMessages(null); super.onDestroy() }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        when (requestCode) {
            BACKUP_SAVE -> background({
                val list = MediaHost.call(this, "GET", "discover/addons").objects("addons")
                    .map { BackupCore.Addon(it.optString("url"), it.optBoolean("enabled", true)) }
                val version = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
                val text = BackupCore.export(cfg.backupValues(), list, version, System.currentTimeMillis(), MediaHost.engine(this).backupMonitored())
                contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) } ?: error("Could not write the file")
            }) { r -> design.snackbar(if (r.isSuccess) getString(R.string.backup_saved) else r.exceptionOrNull()!!.text(), long = r.isFailure) }
            BACKUP_RESTORE -> background({
                val bytes = contentResolver.openInputStream(uri)?.use { ImportCore.read(it, 16 shl 20) }
                    ?: error(getString(R.string.backup_bad_file))
                val restored = BackupCore.parse(String(bytes))
                // A folder of another phone, or of a drive that isn't here, is left out.
                cfg.restore(restored.prefs.filter { (k, v) -> !k.startsWith("folder.") || java.io.File(v as String).let { it.isAbsolute && (it.isDirectory || it.mkdirs()) && it.canWrite() } })
                UpdateJobService.schedule(this)
                val have = MediaHost.call(this, "GET", "discover/addons").objects("addons").map { it.optString("url") }.toSet()
                var failed = 0
                for (a in restored.addons) {
                    runCatching {
                        if (a.url !in have) MediaHost.call(this, "POST", "discover/addons", body = JSONObject().put("url", a.url))
                        MediaHost.call(this, "POST", "discover/addons/toggle", body = JSONObject().put("url", a.url).put("enabled", a.enabled))
                    }.onFailure { failed++ }
                }
                MediaHost.engine(this).restoreMonitored(restored.monitored)
                if (ServerService.running) ServerService.restart(this)
                failed
            }) { r ->
                r.onFailure { design.snackbar(it.text(), long = true) }
                r.onSuccess { failed ->
                    design.snackbar(if (failed == 0) getString(R.string.backup_restored) else getString(R.string.backup_restored_partly, failed), long = failed > 0)
                    ui.postDelayed({ recreate() }, 900)
                }
            }
        }
    }

    /** Opens a GitHub issue with the phone's details filled in; the user reads and sends it. */
    private fun sendFeedback(idea: Boolean) {
        val d = FeedbackCore.Device(packageManager.getPackageInfo(packageName, 0).versionName.orEmpty(), "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            "${Build.MANUFACTURER} ${Build.MODEL}", Locale.getDefault().language, Build.SUPPORTED_ABIS.firstOrNull().orEmpty())
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(FeedbackCore.issueUrl(idea, d)))) }.onFailure { design.snackbar(it.text()) }
    }

    private companion object { const val BACKUP_SAVE = 51; const val BACKUP_RESTORE = 52 }
}
