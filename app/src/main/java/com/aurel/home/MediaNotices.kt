package com.aurel.home

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

/** Notifications for downloads and the library: finished, filed, waiting for review, out of space. Off with [Config.mediaNotices]. */
class MediaNotices(private val ctx: Context, private val cfg: Config) {
    /** In the app's language, not the phone's. */
    private val strings get() = AppLocale.wrap(ctx, cfg.language)
    private val nm = ctx.getSystemService(NotificationManager::class.java)

    private fun allowed() = cfg.mediaNotices &&
        (Build.VERSION.SDK_INT < 33 || ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    private fun post(id: Int, title: String, text: String, screen: Class<*>) {
        if (!allowed()) return
        nm.createNotificationChannel(NotificationChannel(CHANNEL, strings.getString(R.string.notice_channel), NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(ctx, id, Intent(ctx, screen).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = Notification.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.ic_stat).setContentTitle(title).setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text)).setContentIntent(open).setAutoCancel(true).build()
        runCatching { nm.notify(id, n) }
    }

    fun downloaded(name: String) = post(ID_DONE + (name.hashCode() and 0xfff), strings.getString(R.string.notice_downloaded), name, DownloadsActivity::class.java)

    fun failed(name: String, reason: String) = post(ID_FAILED + (name.hashCode() and 0xfff), strings.getString(R.string.notice_failed, name), reason, DownloadsActivity::class.java)

    fun filed(destinations: List<String>) {
        if (destinations.isEmpty()) return
        val names = destinations.map { it.substringAfterLast('/').substringBeforeLast('.') }
        post(ID_FILED, strings.resources.getQuantityString(R.plurals.notice_filed, names.size, names.size), names.take(6).joinToString("\n"), LibraryActivity::class.java)
    }

    fun review(count: Int) = post(ID_REVIEW, strings.getString(R.string.notice_review), strings.resources.getQuantityString(R.plurals.notice_review_body, count, count), OrganizerActivity::class.java)

    fun lowSpace(folder: String, free: String) = post(ID_SPACE, strings.getString(R.string.notice_space), strings.getString(R.string.notice_space_body, folder, free), DownloadsActivity::class.java)

    fun trouble(app: String, reason: String) = post(ID_TROUBLE + (app.hashCode() and 0xff), strings.getString(R.string.notice_trouble, app), reason, AppsActivity::class.java)

    fun error(text: String) = post(ID_ERROR, strings.getString(R.string.notice_error), text, OrganizerActivity::class.java)

    companion object {
        private const val CHANNEL = "media"
        private const val ID_FILED = 7101
        private const val ID_TROUBLE = 7200
        private const val ID_REVIEW = 7102
        private const val ID_SPACE = 7103
        private const val ID_ERROR = 7104
        private const val ID_DONE = 7200
        private const val ID_FAILED = 12000
    }
}
