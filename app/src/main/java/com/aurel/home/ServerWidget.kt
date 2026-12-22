package com.aurel.home

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.RemoteViews

/** Home-screen widget: whether the server runs and what is downloading. Tap it to open Aurel. */
class ServerWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = update(context, manager, ids)

    companion object {
        @Volatile private var lastLine = ""

        /** Redraws every placed widget; cheap when none is placed or nothing changed since [force] was last used. */
        fun refresh(ctx: Context, force: Boolean = false) {
            val manager = AppWidgetManager.getInstance(ctx)
            val ids = manager.getAppWidgetIds(ComponentName(ctx, ServerWidget::class.java))
            if (ids.isEmpty()) return
            val line = describe(ctx)
            if (!force && line == lastLine) return
            lastLine = line
            update(ctx, manager, ids)
        }

        private fun strings(ctx: Context) = AppLocale.wrap(ctx, Config(ctx).language)

        private fun describe(context: Context): String {
            val ctx = strings(context)
            val engine = MediaHost.instance?.engine
            val (n, speed) = engine?.downloadSummary() ?: (0 to 0L)
            return if (!ServerService.running) ctx.getString(R.string.widget_stopped)
            else if (n > 0) ctx.getString(R.string.dl_overview_card, n, DownloadsCore.speedText(speed))
            else ctx.getString(R.string.widget_idle)
        }

        private fun update(ctx: Context, manager: AppWidgetManager, ids: IntArray) {
            val views = RemoteViews(ctx.packageName, R.layout.widget_server)
            views.setTextViewText(R.id.widget_state, strings(ctx).getString(if (ServerService.running) R.string.widget_running else R.string.widget_stopped_title))
            views.setTextViewText(R.id.widget_line, describe(ctx))
            val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            views.setOnClickPendingIntent(R.id.widget_root, open)
            manager.updateAppWidget(ids, views)
        }

        /** Both the widget and the quick tile follow the server: call when it starts or stops. */
        fun serverChanged(ctx: Context) {
            refresh(ctx, force = true)
            runCatching { TileService.requestListeningState(ctx, ComponentName(ctx, ServerTile::class.java)) }
        }
    }
}

/** Quick Settings tile that starts and stops the server. */
class ServerTile : TileService() {
    override fun onStartListening() = paint()

    override fun onClick() {
        if (ServerService.running || ServerService.active) ServerService.stop(this) else ServerService.start(this)
        // The state changes a moment later: ServerWidget.serverChanged asks for another repaint then.
        paint(!(ServerService.running || ServerService.active))
    }

    private fun paint(on: Boolean = ServerService.running || ServerService.active) {
        val tile = qsTile ?: return
        tile.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(R.string.app_name)
        tile.updateTile()
    }
}
