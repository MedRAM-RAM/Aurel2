package com.aurel.home

import android.content.Context
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Which installed apps have a newer version in Alpine's repositories. Checked in the background and kept in memory. */
object AppUpdates {
    private const val CHECK_EVERY_MS = 6 * 3600_000L

    private val known = ConcurrentHashMap<String, AppUpdatesCore.UpdateInfo>()
    @Volatile var checking = false; private set
    @Volatile private var lastCheck = 0L

    fun statusFor(apps: Apps, alpine: Alpine, app: AppDef): AppUpdatesCore.UpdateInfo? {
        if (!apps.isInstalled(app)) return null
        val info = known[app.id]
        if (info != null && !checking) return info
        return AppUpdatesCore.UpdateInfo(
            if (checking) AppUpdatesCore.STATUS_CHECKING else AppUpdatesCore.STATUS_UNKNOWN,
            info?.installedVersion ?: app.packages.firstOrNull()?.let { installed(alpine)[it] }, info?.availableVersion, checkedAt = info?.checkedAt ?: 0,
        )
    }

    fun eligibleApps(apps: Apps): List<AppDef> = apps.installed().filter { known[it.id]?.eligible == true }

    fun invalidate(appId: String? = null) {
        if (appId == null) known.clear() else known.remove(appId)
        lastCheck = 0
    }

    /** Starts a background check if one is due or [force]d; never blocks. */
    fun maybeCheckAsync(ctx: Context, force: Boolean = false): Boolean {
        val app = ctx.applicationContext
        val paths = Paths(app)
        val installed = Apps(app, paths).installed()
        synchronized(this) {
            if (checking) return true
            if (installed.isEmpty() || Jobs.running) return false
            if (!force && installed.all { known.containsKey(it.id) } && System.currentTimeMillis() - lastCheck <= CHECK_EVERY_MS) return false
            checking = true
        }
        Thread({
            try {
                check(Alpine(app, paths), installed)
            } finally {
                checking = false
            }
        }, "app-update-check").apply { isDaemon = true; start() }
        return true
    }

    private fun check(alpine: Alpine, apps: List<AppDef>) {
        val versions = installed(alpine); val now = System.currentTimeMillis() / 1000
        val lines = mutableListOf<String>()
        val failure = if (!alpine.installed) "Alpine is not installed" else runCatching {
            val rc = alpine.run("apk update && apk version -l '<'", lines::add)
            if (rc == 0) null else lines.lastOrNull { it.isNotBlank() }?.trim() ?: "apk update exited with $rc"
        }.getOrElse { it.message ?: it.javaClass.simpleName }
        // An install started meanwhile holds apk's lock: its failure says nothing, and it checks again when done.
        if (failure != null && Jobs.running) return
        val upgradable = AppUpdatesCore.parseApkUpgradable(lines.joinToString("\n"), versions)
        for (a in apps) known[a.id] =
            if (failure == null) AppUpdatesCore.checkApk(a.packages, versions, upgradable, now)
            else AppUpdatesCore.UpdateInfo(AppUpdatesCore.STATUS_ERROR, a.packages.firstOrNull()?.let { versions[it] }, error = failure, checkedAt = now)
        lastCheck = System.currentTimeMillis()
    }

    private fun installed(alpine: Alpine): Map<String, String> =
        runCatching { AppUpdatesCore.parseApkInstalled(File(alpine.root, "lib/apk/db/installed").readText()) }.getOrDefault(emptyMap())
}
