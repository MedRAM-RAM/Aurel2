package com.aurel.home

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

/**
 * Updates the app: downloads the APK for this phone's CPU from the
 * latest GitHub release, checks it is Aurel
 * signed with the same key, and hands it to PackageInstaller.
 *
 * Installing always requires confirmation on the phone.
 */
object Updater {
    private const val REPO = "MedRAM-RAM/Aurel2"
    private const val CHANNEL = "updates"
    private const val NOTIFICATION_ID = 2
    private const val CHECK_EVERY_MS = 6 * 3600_000L

    /** idle, downloading, installing (handed to Android), confirm (waiting on the phone), failed. */
    @Volatile var state = "idle"; private set
    @Volatile private var confirmSince = 0L
    @Volatile var error: String? = null; private set
    @Volatile private var done = 0L
    @Volatile private var total = 0L
    @Volatile private var latest: JSONObject? = null
    @Volatile private var checkedAt = 0L
    @Volatile private var checkError: String? = null

    fun json(ctx: Context, refresh: Boolean): JSONObject {
        if (refresh || System.currentTimeMillis() - checkedAt > CHECK_EVERY_MS) check(ctx)
        // Dismissing Android's prompt doesn't always report back; don't wait on it forever.
        if (state == "confirm" && System.currentTimeMillis() - confirmSince > 10 * 60_000L) state = "idle"
        val current = installed(ctx)
        val l = latest
        return JSONObject()
            .put("version", current.versionName)
            .put("versionCode", current.longVersionCode)
            .put("latest", l ?: JSONObject.NULL)
            .put("available", l != null && newer(l.getString("version"), current.versionName ?: ""))
            .put("checkError", checkError ?: JSONObject.NULL)
            .put("staged", staged(ctx) ?: JSONObject.NULL)
            .put("autoUpdate", Config(ctx).autoUpdate)
            .put("checkedAt", checkedAt / 1000)
            .put("state", if (staging) "staging" else state)
            .put("error", error ?: JSONObject.NULL)
            .put("done", done)
            .put("total", total)
            // Without "Install unknown apps", Android shows a settings shortcut in the prompt instead.
            .put("allowed", ctx.packageManager.canRequestPackageInstalls())
    }

    /** Reads the newest release from GitHub and picks the APK for this phone. */
    @Synchronized private fun check(ctx: Context) {
        checkedAt = System.currentTimeMillis()
        try {
            val abi = when (Apps.archFor(Paths(ctx).libDir)) { "arm64" -> "arm64-v8a"; "arm" -> "armeabi-v7a"; else -> "x86_64" }
            val stableOnly = '-' !in installed(ctx).versionName.orEmpty()
            val conn = open("https://api.github.com/repos/$REPO/releases?per_page=50", ctx)
            val releases = conn.inputStream.bufferedReader().use { JSONArray(it.readText()) }
            val rel = newest(releases, stableOnly, abi) ?: throw IOException("No compatible release for $abi")
            val apk = requireNotNull(UpdateCore.asset(rel, abi, stableOnly))
            val assets = rel.getJSONArray("assets")
            val checksum = (0 until assets.length()).mapNotNull { assets.optJSONObject(it) }
                .firstOrNull { it.optString("name") == apk.getString("name") + ".sha256" }
            val url = apk.getString("browser_download_url")
            if (!url.startsWith("https://")) throw IOException("Invalid update URL")
            latest = JSONObject()
                .put("version", rel.getString("tag_name").removePrefix("v"))
                .put("name", rel.optString("name"))
                .put("notes", if (rel.isNull("body")) "" else rel.optString("body").trim())
                .put("url", rel.optString("html_url"))
                .put("published", rel.optString("published_at"))
                .put("apk", url)
                .put("apkName", apk.getString("name"))
                .put("sha", checksum?.optString("browser_download_url") ?: JSONObject.NULL)
                .put("digest", apk.optString("digest"))
                .put("size", apk.getLong("size"))
            checkError = null
            if (state == "failed") { state = "idle"; error = null }
        } catch (e: Exception) {
            latest = null
            checkError = "Couldn't check GitHub for updates: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    private val busy get() = state == "downloading" || state == "installing" || state == "confirm"

    private fun allowedNetwork(ctx: Context): Boolean {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return UpdateCore.allowed(Config(ctx).autoUpdate, caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI), cm.isActiveNetworkMetered)
    }

    /** The same integrity checks apply to cached, manual and scheduled downloads. */
    private fun fetch(ctx: Context, release: JSONObject, apk: File, cached: File? = null, background: Boolean = false) {
        fun checkNetwork() {
            if (background && !allowedNetwork(ctx)) throw IOException("Waiting for an allowed network")
        }
        checkNetwork()
        val digest = release.optString("digest")
        val expected = if (digest.startsWith("sha256:")) digest.removePrefix("sha256:") else {
            val url = release.optString("sha")
            if (!url.startsWith("https://")) throw IOException("Missing update checksum")
            parseSha(open(url, ctx).inputStream.bufferedReader().use { it.readLine().orEmpty() })
                ?: throw IOException("Invalid update checksum")
        }
        checkNetwork()
        val size = release.getLong("size")
        if (!background) total = size
        val input = cached?.inputStream() ?: open(release.getString("apk"), ctx).inputStream
        var nextCheck = 0L
        input.use {
            apk.outputStream().use { out ->
                UpdateCore.copyVerified(input, out, size, expected) { bytes ->
                    if (!background) done = bytes
                    if (background && bytes >= nextCheck) {
                        checkNetwork()
                        nextCheck = bytes + 512 * 1024
                    }
                }
            }
        }
        verify(ctx, apk, release.getString("version"))
    }

    fun installLatest(ctx: Context): String? {
        val release = latest ?: return "Check for updates first"
        synchronized(this) {
            if (busy || staging) return "An update is already in progress"
            state = "downloading"; error = null; done = 0; total = 0
        }
        Thread({
            val apk = File(ctx.cacheDir, "update.apk")
            val cached = stagedFile(ctx, release.getString("version")).takeIf { it.isFile }
            try {
                try {
                    fetch(ctx, release, apk, cached)
                } catch (e: IOException) {
                    cached?.delete()
                    throw e
                }
                state = "installing"
                install(ctx, apk)
            } catch (e: Exception) {
                fail(e.message ?: e.toString())
            } finally { apk.delete() }
        }, "updater").apply { isDaemon = true; start() }
        return null
    }

    private fun fail(message: String) {
        error = message
        state = "failed"
    }

    /** Checks that [apk] is this app, not older, and signed with the same key; throws with the reason otherwise. */
    private fun verify(ctx: Context, apk: File, version: String) {
        val pm = ctx.packageManager
        @Suppress("DEPRECATION")
        // Android 10 leaves signingInfo empty for archives unless GET_SIGNATURES is asked for too.
        val info = pm.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES)
            ?: throw IOException("That file isn't an Android app")
        if (info.packageName != ctx.packageName) throw IOException("That APK is ${info.packageName}, not Aurel")
        val mine = installed(ctx)
        if (info.versionName != version) throw IOException("APK version does not match the release")
        if (info.longVersionCode <= mine.longVersionCode) {
            throw IOException("That APK is an older version (${info.versionName}); Android won't downgrade")
        }
        @Suppress("DEPRECATION")
        val theirs = (info.signingInfo?.apkContentsSigners ?: info.signatures).orEmpty().map { it.toCharsString() }.toSet()
        val ours = mine.signingInfo?.apkContentsSigners.orEmpty().map { it.toCharsString() }.toSet()
        if (ours.isEmpty() || theirs != ours) throw IOException("That APK is signed with a different key (a debug build?), so it can't update this install")
    }

    private fun install(ctx: Context, apk: File) {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ctx.packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("aurel.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                // The server comes back after the update even if it doesn't start on boot.
                Config(ctx).resumeAfterUpdate = ServerService.running
                val done = PendingIntent.getBroadcast(
                    ctx, id, Intent(ctx, UpdateReceiver::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                )
                session.commit(done.intentSender)
            }
        } catch (e: Exception) {
            Config(ctx).resumeAfterUpdate = false
            runCatching { installer.abandonSession(id) }
            throw e
        }
    }

    // --- background download -------------------------------------------------------------------

    @Volatile private var staging = false

    private fun stagedFile(ctx: Context, version: String) = File(File(ctx.filesDir, "updates"), "aurel-$version.apk")

    /** The version of the newest release if its APK is already downloaded and checked. */
    private fun staged(ctx: Context): String? = latest?.optString("version")?.takeIf { it.isNotEmpty() && stagedFile(ctx, it).isFile }

    /** "<64 hex>  name" (sha256sum's format) -> the hash. */
    fun parseSha(text: String): String? = Regex("""^\s*([0-9a-fA-F]{64})\b""").find(text)?.groupValues?.get(1)?.lowercase()

    /**
     * Run by [UpdateJobService] on the network the user allowed: looks for a newer release and, if there is
     * one, downloads its APK, checks it (checksum, app, version, signing key) and keeps it for the install,
     * which Android still asks the user to confirm. Returns an error message, or null.
     */
    fun autoDownload(ctx: Context): String? {
        if (!allowedNetwork(ctx)) return null
        synchronized(this) { if (busy || staging) return null; staging = true }
        try {
            check(ctx)
            val l = latest ?: return checkError
            val version = l.getString("version")
            val dir = File(ctx.filesDir, "updates").also { it.mkdirs() }
            if (!newer(version, installed(ctx).versionName ?: "")) { dir.listFiles()?.forEach { it.delete() }; return null }
            val target = stagedFile(ctx, version)
            if (!target.isFile || target.length() != l.getLong("size")) {
                val part = File(dir, "incoming.apk").also { it.delete() }
                try {
                    fetch(ctx, l, part, background = true)
                    if (!part.renameTo(target)) throw IOException("Could not keep the downloaded update")
                } finally { part.delete() }
            }
            dir.listFiles()?.filter { it != target }?.forEach { it.delete() }
            notifyReady(ctx, version)
            return null
        } catch (e: Exception) {
            return e.message ?: e.javaClass.simpleName
        } finally { staging = false }
    }

    private fun notifyReady(ctx: Context, version: String) {
        val cfg = Config(ctx)
        if (cfg.updateNotified == version) return
        val text = AppLocale.wrap(ctx, cfg.language)
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, text.getString(R.string.settings_updates), NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(ctx, 1, Intent(ctx, SettingsActivity::class.java).putExtra("updates", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        runCatching {
            nm.notify(NOTIFICATION_ID + 1, Notification.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(text.getString(R.string.update_ready_title, version)).setContentText(text.getString(R.string.update_ready_body))
                .setContentIntent(open).setAutoCancel(true).build())
            cfg.updateNotified = version
        }
    }

    private fun installed(ctx: Context): PackageInfo =
        ctx.packageManager.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNING_CERTIFICATES)

    private fun open(url: String, ctx: Context): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        conn.setRequestProperty("User-Agent", "Aurel/${installed(ctx).versionName}")
        conn.setRequestProperty("Accept", if ("api.github.com" in url) "application/vnd.github+json" else "application/octet-stream")
        val code = conn.responseCode
        if (code != 200) {
            conn.disconnect()
            throw IOException("$code from ${URL(url).host}")
        }
        return conn
    }

    /** A stable installation ignores preview builds even when they have a higher version. */
    fun newest(releases: JSONArray, stableOnly: Boolean = false, abi: String = "arm64-v8a"): JSONObject? =
        (0 until releases.length()).mapNotNull { releases.optJSONObject(it) }
            .filter { UpdateCore.asset(it, abi, stableOnly) != null }
            .fold(null as JSONObject?) { best, r ->
                if (best == null || newer(r.getString("tag_name").removePrefix("v"), best.getString("tag_name").removePrefix("v"))) r else best
            }

    /** "0.8.10" > "0.8.9"; a pre-release suffix only breaks ties. */
    fun newer(a: String, b: String): Boolean {
        fun parts(v: String) = v.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val (x, y) = parts(a) to parts(b)
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return '-' in b && '-' !in a
    }

    /** Result of a PackageInstaller session. */
    class UpdateReceiver : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    @Suppress("DEPRECATION")
                    val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                    state = "confirm"
                    confirmSince = System.currentTimeMillis()
                    askOnPhone(ctx, confirm)
                }
                PackageInstaller.STATUS_SUCCESS -> state = "idle"
                else -> {
                    Config(ctx).resumeAfterUpdate = false
                    ctx.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
                    fail(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Android didn't install the update")
                }
            }
        }

        /**
         * Android won't let a background app open the prompt itself, so a notification does;
         * if the Aurel screen is open, the prompt appears straight away.
         */
        private fun askOnPhone(ctx: Context, confirm: Intent) {
            confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                ctx.startActivity(confirm)
            } catch (_: Exception) {
            }
            val nm = ctx.getSystemService(NotificationManager::class.java)
            val text = AppLocale.wrap(ctx, Config(ctx).language)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, text.getString(R.string.settings_updates), NotificationManager.IMPORTANCE_HIGH))
            val tap = PendingIntent.getActivity(ctx, 0, confirm, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            nm.notify(
                NOTIFICATION_ID,
                Notification.Builder(ctx, CHANNEL)
                    .setSmallIcon(R.drawable.ic_stat)
                    .setContentTitle(text.getString(R.string.settings_updates))
                    .setContentText(text.getString(R.string.update_ready_body))
                    .setContentIntent(tap)
                    .setAutoCancel(true)
                    .build(),
            )
        }
    }
}
