package com.aurel.home

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import java.util.concurrent.Executors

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
        private const val ACTION_STOP = "com.aurel.home.STOP"
        private const val ACTION_UPDATE_ALL = "com.aurel.home.UPDATE_ALL"
        private const val EXTRA_APP = "app"
        private const val EXTRA_APPS = "apps"
        private const val EXTRA_DELETE_DATA = "deleteData"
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

        /** Brings [app] to the newest version: its Alpine packages and install script. Data is kept. */
        fun update(ctx: Context, app: AppDef) = startJob(ctx, ACTION_UPDATE, app)

        /** Updates each app in [ids] sequentially inside a single batched server restart. */
        fun updateAll(ctx: Context, ids: List<String>) {
            if (ids.isEmpty()) return
            ctx.startForegroundService(
                Intent(ctx, ServerService::class.java).setAction(ACTION_UPDATE_ALL)
                    .putStringArrayListExtra(EXTRA_APPS, ArrayList(ids))
            )
        }

        /** Removes [app]; with [deleteData] also its settings and database. The media library always stays. */
        fun uninstall(ctx: Context, app: AppDef, deleteData: Boolean) = startJob(ctx, ACTION_UNINSTALL, app, deleteData)

        /** Resets [app] to a fresh install: its settings and database go, the media library stays. */
        fun clearData(ctx: Context, app: AppDef) = startJob(ctx, ACTION_CLEAR, app, true)

        private fun startJob(ctx: Context, action: String, app: AppDef, deleteData: Boolean = false) {
            ctx.startForegroundService(Intent(ctx, ServerService::class.java).setAction(action).putExtra(EXTRA_APP, app.id).putExtra(EXTRA_DELETE_DATA, deleteData))
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, ServerService::class.java))
        }
    }

    @Volatile private var stopping = false
    private var ownedSupervisor: Supervisor? = null

    // App installs can take many minutes; they run beside the supervisor, one at a time.
    private val installer = Executors.newSingleThreadExecutor()
    private lateinit var cfg: Config
    /** Texts in the app's language, not the phone's. */
    private val strings get() = AppLocale.wrap(this, cfg.language)
    private var network: ConnectivityManager.NetworkCallback? = null
    private var media: MediaHost? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        cfg = Config(this)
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
        watchNetwork()
        ServerWidget.serverChanged(this)
    }

    /** The DNS servers change with the network, and what failed while offline is tried again at once. */
    private fun watchNetwork() {
        val callback = object : ConnectivityManager.NetworkCallback() {
            private var last: Network? = null
            private var dns: List<java.net.InetAddress>? = null
            override fun onAvailable(n: Network) { if (last != n) { last = n; media?.engine?.online() } }
            override fun onLost(n: Network) { last = null }
            override fun onLinkPropertiesChanged(n: Network, link: LinkProperties) {
                if (dns == link.dnsServers) return
                dns = link.dnsServers
                runCatching { worker.execute { if (!stopping) runCatching { Alpine(this@ServerService, Paths(this@ServerService)).let { if (it.installed) it.writeNetwork() } } } }
            }
        }
        runCatching { getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(callback); network = callback }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { stopSelf(); return START_NOT_STICKY }
            ACTION_RESTART -> worker.execute { shutdown(); launch() }
            ACTION_INSTALL, ACTION_UNINSTALL, ACTION_CLEAR, ACTION_UPDATE -> {
                val id = intent.getStringExtra(EXTRA_APP)
                val action = intent.action!!
                val deleteData = intent.getBooleanExtra(EXTRA_DELETE_DATA, false)
                installer.execute { runJob(id, action, deleteData) }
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
        network?.let { runCatching { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) } }
        installer.shutdownNow()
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
        if (alpine.installed) alpine.refresh()
        val names = Apps(this, paths).catalog.associate { it.id to it.name }
        val next = Supervisor(paths, Services.enabled(this, paths, cfg)) { name, reason -> MediaNotices(this, cfg).trouble(names[name] ?: name, reason) }
        if (stopping) return
        ownedSupervisor = next
        supervisor = next
        next.start()
        ServerWidget.serverChanged(applicationContext)
    }

    private fun runJob(id: String?, action: String, deleteData: Boolean) {
        val paths = Paths(this)
        val apps = Apps(this, paths)
        val app = apps.catalog.firstOrNull { it.id == id } ?: return
        val alpine = Alpine(this, paths)
        val install = action == ACTION_INSTALL
        Jobs.begin(
            strings.getString(when (action) {
                ACTION_INSTALL -> R.string.job_installing
                ACTION_CLEAR -> R.string.job_resetting
                ACTION_UPDATE -> R.string.job_updating
                else -> R.string.job_removing
            }, app.name), listOf(app.id)
        )
        val error = try {
            if (action == ACTION_CLEAR) {
                if (!apps.isInstalled(app)) throw java.io.IOException("${app.name} isn't installed")
                apps.markInstalled(app, false)
                worker.submit { shutdown(); launch() }.get()
                wipe(app, alpine)
                // Recreates the default settings the install script writes.
                val rc = alpine.run(app.install, Jobs::line)
                apps.markInstalled(app, true)
                if (rc == 0) null else "install script exited with $rc"
            } else if (action == ACTION_UPDATE) {
                if (!apps.isInstalled(app)) throw java.io.IOException("${app.name} isn't installed")
                // Stop it first: packages are replaced under it.
                apps.markInstalled(app, false)
                worker.submit { shutdown(); launch() }.get()
                try {
                    Jobs.line("Upgrading Alpine packages")
                    val rc = alpine.run("apk update && apk upgrade --no-cache", Jobs::line)
                    if (rc != 0) throw java.io.IOException("apk upgrade exited with $rc")
                    installApp(app, apps, alpine)
                } finally {
                    // An app that was installed stays installed, even if the update failed half way.
                    apps.markInstalled(app, true)
                }
            } else if (install) {
                installApp(app, apps, alpine)
            } else {
                // Stop it before deleting its files.
                apps.markInstalled(app, false)
                worker.submit { shutdown(); launch() }.get()
                val rc = alpine.run(app.uninstall, Jobs::line)
                if (deleteData) wipe(app, alpine)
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
        Jobs.begin(strings.getString(R.string.apps_update_all), targets.map { it.id })
        val succeeded = mutableListOf<String>()
        val failed = mutableListOf<Pair<String, String>>()
        for (app in targets) apps.markInstalled(app, false)
        try {
            worker.submit { shutdown(); launch() }.get()
            var apkUpgradeError: String? = null
            Jobs.line("Upgrading Alpine packages")
            try {
                alpine.ensure(Jobs::line)
                val rc = alpine.run("apk update && apk upgrade --no-cache", Jobs::line)
                if (rc != 0) apkUpgradeError = "apk upgrade exited with $rc"
            } catch (e: Exception) {
                apkUpgradeError = e.message ?: e.toString()
            }
            targets.forEachIndexed { index, app ->
                Jobs.step(strings.getString(R.string.job_updating, app.name) + " (${index + 1}/${targets.size})")
                val err = if (apkUpgradeError != null) {
                    Jobs.line("Skipped ${app.name}: $apkUpgradeError")
                    apkUpgradeError
                } else {
                    try {
                        installApp(app, apps, alpine)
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

    /** Runs [app]'s install script; returns an error, or null. */
    private fun installApp(app: AppDef, apps: Apps, alpine: Alpine): String? {
        alpine.ensure(Jobs::line)
        val rc = alpine.run(app.install, Jobs::line)
        if (rc == 0) apps.markInstalled(app, true)
        return if (rc == 0) null else "install script exited with $rc"
    }

    /** Deletes [app]'s settings and database; never the media library. */
    private fun wipe(app: AppDef, alpine: Alpine) {
        for (p in app.data) {
            Jobs.line("Deleting $p")
            alpine.removeGuest(p)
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
        nm.createNotificationChannel(NotificationChannel(CHANNEL, strings.getString(R.string.state_channel), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(strings.getString(R.string.notification_running))
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, strings.getString(R.string.home_stop_server),
                PendingIntent.getService(this, 1, Intent(this, ServerService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)).build())
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }
}
