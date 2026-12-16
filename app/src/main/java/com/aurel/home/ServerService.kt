package com.aurel.home

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Foreground service that owns the [Supervisor]. It holds a partial wakelock and a Wi-Fi lock
 * so the CPU and radio stay up with the screen off.
 */
class ServerService : Service() {
    companion object {
        private const val ACTION_RESTART = "com.aurel.home.RESTART"
        private const val ACTION_INSTALL = "com.aurel.home.INSTALL"
        private const val ACTION_UNINSTALL = "com.aurel.home.UNINSTALL"
        private const val ACTION_CLEAR = "com.aurel.home.CLEAR"
        private const val ACTION_UPDATE = "com.aurel.home.UPDATE"
        private const val ACTION_UPDATE_ALL = "com.aurel.home.UPDATE_ALL"
        private const val EXTRA_APP = "app"
        private const val EXTRA_APPS = "apps"
        private const val EXTRA_DELETE_DATA = "deleteData"
        private const val EXTRA_DELETE_LIBRARY = "deleteLibrary"
        private const val CHANNEL = "server"
        private const val NOTIFICATION_ID = 1
        // Keep stop/start ordered even if Android creates a new service while the old one stops.
        private val worker = Executors.newSingleThreadExecutor()

        @Volatile
        var supervisor: Supervisor? = null
            private set

        val running get() = supervisor != null

        /** Includes startup/restarts, while the supervisor may be temporarily absent. */
        @Volatile var active = false
            private set

        fun start(ctx: Context) {
            ctx.startForegroundService(Intent(ctx, ServerService::class.java))
        }

        fun restart(ctx: Context) {
            ctx.startForegroundService(Intent(ctx, ServerService::class.java).setAction(ACTION_RESTART))
        }

        fun install(ctx: Context, app: AppDef) = startJob(ctx, ACTION_INSTALL, app)

        /** Brings [app] to the newest version: its Alpine packages, images and install script. Data is kept. */
        fun update(ctx: Context, app: AppDef) = startJob(ctx, ACTION_UPDATE, app)

        /** Updates each app in [ids] sequentially inside a single batched server restart. */
        fun updateAll(ctx: Context, ids: List<String>) {
            if (ids.isEmpty()) return
            ctx.startForegroundService(
                Intent(ctx, ServerService::class.java).setAction(ACTION_UPDATE_ALL)
                    .putStringArrayListExtra(EXTRA_APPS, ArrayList(ids))
            )
        }

        /** Removes [app]; with [deleteData] also its settings and database, with [deleteLibrary] its library. */
        fun uninstall(ctx: Context, app: AppDef, deleteData: Boolean = false, deleteLibrary: Boolean = false) =
            startJob(ctx, ACTION_UNINSTALL, app, deleteData, deleteLibrary)

        /** Resets [app] to a fresh install: settings and database go; the library only with [deleteLibrary]. */
        fun clearData(ctx: Context, app: AppDef, deleteLibrary: Boolean) =
            startJob(ctx, ACTION_CLEAR, app, true, deleteLibrary)

        private fun startJob(
            ctx: Context, action: String, app: AppDef, deleteData: Boolean = false, deleteLibrary: Boolean = false,
        ) {
            ctx.startForegroundService(
                Intent(ctx, ServerService::class.java).setAction(action).putExtra(EXTRA_APP, app.id)
                    .putExtra(EXTRA_DELETE_DATA, deleteData).putExtra(EXTRA_DELETE_LIBRARY, deleteLibrary)
            )
        }

        @Volatile private var current: ServerService? = null

        /** Runs [block] on the job queue, after any install or deploy already queued; null if the service is off. */
        fun submitJob(block: () -> Unit): java.util.concurrent.Future<*>? =
            current?.installer?.let { try { it.submit(block) } catch (_: java.util.concurrent.RejectedExecutionException) { null } }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, ServerService::class.java))
        }
    }

    @Volatile private var stopping = false
    private var ownedSupervisor: Supervisor? = null

    // App installs can take many minutes; they run beside the supervisor, one at a time.
    private val installer = Executors.newSingleThreadExecutor()
    private val scheduler = Executors.newSingleThreadScheduledExecutor()
    private var media: MediaHost? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        active = true
        startInForeground()
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "aurel:server")
            .apply { setReferenceCounted(false); acquire() }
        @Suppress("DEPRECATION")
        wifiLock = getSystemService(WifiManager::class.java)
            .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "aurel:server")
            .apply { setReferenceCounted(false); acquire() }
        worker.execute(::launch)
        media = MediaHost(this).also {
            try {
                it.start()
            } catch (e: Exception) {
                Jobs.line("media engine could not start: ${e.message}")
            }
        }
        current = this
        ServerWidget.serverChanged(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_RESTART -> worker.execute { shutdown(); launch() }
            ACTION_INSTALL, ACTION_UNINSTALL, ACTION_CLEAR, ACTION_UPDATE -> {
                val id = intent.getStringExtra(EXTRA_APP)
                val action = intent.action!!
                val deleteData = intent.getBooleanExtra(EXTRA_DELETE_DATA, false)
                val deleteLibrary = intent.getBooleanExtra(EXTRA_DELETE_LIBRARY, false)
                installer.execute { runJob(id, action, deleteData, deleteLibrary) }
            }
            ACTION_UPDATE_ALL -> {
                val ids = intent.getStringArrayListExtra(EXTRA_APPS).orEmpty()
                installer.execute { runUpdateAllJob(ids) }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        stopping = true
        active = false
        if (current === this) current = null
        installer.shutdownNow()
        scheduler.shutdownNow()
        val app = applicationContext
        worker.execute { shutdown(); ServerWidget.serverChanged(app) }
        media?.stop()
        wifiLock?.release()
        wakeLock?.release()
        super.onDestroy()
    }

    private fun launch() {
        if (stopping) return
        try {
            startSupervisor()
        } catch (e: Exception) {
            Jobs.line("Server startup failed: ${e.message ?: e.javaClass.simpleName}")
            stopSelf()
        }
    }

    private fun startSupervisor() {
        val paths = Paths(this).also { it.ensure() }
        val alpine = Alpine(this, paths)
        if (alpine.installed) {
            alpine.refresh()
            val apps = Apps(this, paths)
            for (app in apps.installed()) for (key in app.images.keys) {
                apps.imageDir(app, key).takeIf { it.isDirectory }?.let(alpine::prepareRootfs)
            }
        }
        alpine.refreshShellRc()
        val cfg = Config(this)
        val next = Supervisor(paths, Services.enabled(this, paths, cfg))
        if (stopping) return
        ownedSupervisor = next
        supervisor = next
        next.start()
        ServerWidget.serverChanged(applicationContext)
    }

    private fun runJob(id: String?, action: String, deleteData: Boolean, deleteLibrary: Boolean) {
        val paths = Paths(this)
        val apps = Apps(this, paths)
        val app = apps.catalog.firstOrNull { it.id == id } ?: return
        val alpine = Alpine(this, paths)
        val install = action == ACTION_INSTALL
        Jobs.begin(
            when (action) {
                ACTION_INSTALL -> "Installing "
                ACTION_CLEAR -> "Clearing data of "
                ACTION_UPDATE -> "Updating "
                else -> "Removing "
            } + app.name
        )
        val error = try {
            if (action == ACTION_CLEAR) {
                if (!apps.isInstalled(app)) throw java.io.IOException("${app.name} isn't installed")
                apps.markInstalled(app, false)
                worker.submit { shutdown(); launch() }.get()
                wipe(app, apps, alpine, deleteLibrary)
                // Recreates the default settings the install script writes.
                val rc = alpine.run(app.install, Jobs::line)
                apps.markInstalled(app, true)
                if (rc == 0) null else "install script exited with $rc"
            } else if (action == ACTION_UPDATE) {
                if (!apps.isInstalled(app)) throw java.io.IOException("${app.name} isn't installed")
                // Stop it first: packages and images are replaced under it.
                apps.markInstalled(app, false)
                worker.submit { shutdown(); launch() }.get()
                try {
                    Jobs.line("Upgrading Alpine packages")
                    val rc = alpine.run("apk update && apk upgrade --no-cache", Jobs::line)
                    if (rc != 0) throw java.io.IOException("apk upgrade exited with $rc")
                    installApp(app, apps, alpine, paths)
                } finally {
                    // An app that was installed stays installed, even if the update failed half way.
                    apps.markInstalled(app, true)
                }
            } else if (install) {
                installApp(app, apps, alpine, paths)
            } else {
                // Stop it before deleting its files.
                apps.markInstalled(app, false)
                worker.submit { shutdown(); launch() }.get()
                val rc = alpine.run(app.uninstall, Jobs::line)
                // Images are just programs; the app's data lives in appdata/ and is kept.
                for (key in app.images.keys) alpine.removeGuestHost(apps.imageDir(app, key))
                if (deleteData) wipe(app, apps, alpine, deleteLibrary)
                if (rc == 0) null else "uninstall script exited with $rc"
            }
        } catch (e: Exception) {
            e.message ?: e.toString()
        }
        Jobs.finish(error)
        if ((install || action == ACTION_CLEAR || action == ACTION_UPDATE) && apps.isInstalled(app)) worker.execute { shutdown(); launch() }
        when (action) {
            ACTION_UPDATE -> {
                AppUpdates.invalidate()
                AppUpdates.maybeCheckAsync(this, force = true)
            }
            ACTION_INSTALL, ACTION_UNINSTALL, ACTION_CLEAR -> AppUpdates.invalidate(app.id)
        }
    }

    /** Updates [requestedIds] one by one, batching the supervisor stop/start around the whole run. */
    private fun runUpdateAllJob(requestedIds: List<String>) {
        val paths = Paths(this)
        val apps = Apps(this, paths)
        val requested = requestedIds.toSet()
        val targets = apps.installed().filter { it.id in requested }
        if (targets.isEmpty()) return
        val alpine = Alpine(this, paths)
        Jobs.begin("Updating ${targets.size} app${if (targets.size == 1) "" else "s"}")
        val succeeded = mutableListOf<String>()
        val failed = mutableListOf<Pair<String, String>>()
        for (app in targets) apps.markInstalled(app, false)
        try {
            worker.submit { shutdown(); launch() }.get()
            var apkUpgradeError: String? = null
            if (targets.any { it.update.kind == "apk" }) {
                Jobs.line("Upgrading Alpine packages")
                try {
                    alpine.ensure(Jobs::line)
                    val rc = alpine.run("apk update && apk upgrade --no-cache", Jobs::line)
                    if (rc != 0) apkUpgradeError = "apk upgrade exited with $rc"
                } catch (e: Exception) {
                    apkUpgradeError = e.message ?: e.toString()
                }
            }
            targets.forEachIndexed { index, app ->
                Jobs.step("Updating (${index + 1}/${targets.size}): ${app.name}")
                val err = if (app.update.kind == "apk" && apkUpgradeError != null) {
                    Jobs.line("Skipped ${app.name}: $apkUpgradeError")
                    apkUpgradeError
                } else {
                    try {
                        installApp(app, apps, alpine, paths)
                    } catch (e: Exception) {
                        e.message ?: e.toString()
                    }
                }
                if (err == null) {
                    succeeded += app.name
                } else {
                    Jobs.line("${app.name} failed: $err")
                    failed += app.name to err
                }
            }
        } catch (e: Exception) {
            val msg = e.message ?: e.toString()
            for (app in targets) {
                if (app.name !in succeeded && failed.none { it.first == app.name }) {
                    failed += app.name to msg
                }
            }
        } finally {
            for (app in targets) apps.markInstalled(app, true)
        }
        Jobs.finish(AppUpdatesCore.formatBatchSummary(targets.size, succeeded, failed))
        worker.execute { shutdown(); launch() }
        AppUpdates.invalidate()
        AppUpdates.maybeCheckAsync(this, force = true)
    }

    /** Pulls [app]'s images and runs its install script; returns an error, or null. */
    private fun installApp(app: AppDef, apps: Apps, alpine: Alpine, paths: Paths): String? {
        val arch = Oci.archFor(paths.libDir)
        if (app.arches.isNotEmpty() && arch !in app.arches) {
            throw java.io.IOException("${app.name} isn't available for this phone's CPU ($arch)")
        }
        alpine.ensure(Jobs::line)
        for ((key, ref) in app.images) {
            val dir = apps.imageDir(app, key)
            if (Oci.isUpToDate(dir, ref)) {
                Jobs.line("$ref already up to date")
            } else {
                Oci(arch).pull(ref, dir, Jobs::line)
            }
            alpine.prepareRootfs(dir)
        }
        val rc = alpine.run(app.install, Jobs::line)
        if (rc == 0) apps.markInstalled(app, true)
        return if (rc == 0) null else "install script exited with $rc"
    }

    /**
     * Deletes [app]'s settings and database (in Alpine and in appdata/) and, with
     * [deleteLibrary], the contents of its library folder. The library folder itself stays, as
     * it may be one the user picked.
     */
    private fun wipe(app: AppDef, apps: Apps, alpine: Alpine, deleteLibrary: Boolean) {
        val library = apps.libraryDir(app, Config(this), alpine)?.canonicalFile
        for (p in app.data) {
            Jobs.line("Deleting $p")
            alpine.removeGuest(p)
        }
        apps.dataDir(app).listFiles().orEmpty()
            .filter { library == null || it.canonicalFile != library }
            .forEach {
                Jobs.line("Deleting ${it.name}")
                alpine.removeGuestHost(it)
            }
        if (deleteLibrary && library != null && library.isDirectory) {
            Jobs.line("Deleting everything in the library")
            library.listFiles().orEmpty().forEach(alpine::removeGuestHost)
        }
    }

    private fun shutdown() {
        val owned = ownedSupervisor ?: return
        try {
            owned.stop()
        } finally {
            ownedSupervisor = null
            if (supervisor === owned) supervisor = null
        }
    }

    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Server", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(getString(R.string.notification_running))
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }
}
