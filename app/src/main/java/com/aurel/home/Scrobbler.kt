package com.aurel.home

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import android.provider.Settings
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/** Android only shows other players' media sessions to an app with notification access; this service holds it and does nothing else. */
class MediaListener : android.service.notification.NotificationListenerService()

/**
 * Tells Trakt about films and episodes watched in other players on this phone (Stremio, Nuvio, any video app), live,
 * by reading the media session each player publishes. Runs while the server runs; needs notification access.
 */
class Scrobbler(private val ctx: Context) {
    private val cfg = Config(ctx)
    private var timer: ScheduledExecutorService? = null
    private var current: TraktCore.Play? = null
    private var title: TraktCore.Playing? = null
    private var ids: JSONObject? = null
    private val found = HashMap<String, Pair<Long, JSONObject?>>()

    private class Snap(val pkg: String, val title: String, val subtitle: String, val positionMs: Long, val durationMs: Long, val paused: Boolean)

    fun start() {
        if (timer != null) return
        timer = Executors.newSingleThreadScheduledExecutor().also {
            it.scheduleWithFixedDelay({ runCatching { tick() } }, 15, 15, TimeUnit.SECONDS)
        }
    }

    fun stop() { timer?.shutdownNow(); timer = null }

    private fun tick() {
        val trakt = Trakt(cfg)
        val snap = if (cfg.traktScrobble && trakt.connected && hasAccess(ctx)) snapshots().firstOrNull() else null
        var play: TraktCore.Play? = null
        var now: TraktCore.Playing? = null
        var nowIds: JSONObject? = null
        if (snap != null) {
            now = TraktCore.parsePlaying(snap.title, snap.subtitle)
            nowIds = now?.let { resolve(trakt, it) }
            if (now != null && nowIds != null) play = TraktCore.Play(now.key, snap.paused, TraktCore.percent(snap.positionMs, snap.durationMs))
        }
        for (step in TraktCore.steps(current, play)) {
            val (t, i) = if (step.key == now?.key) now to nowIds else title to ids
            if (t == null || i == null) continue
            val action = when (step.act) { TraktCore.Act.START -> "start"; TraktCore.Act.PAUSE -> "pause"; TraktCore.Act.STOP -> "stop" }
            runCatching { trakt.post("/scrobble/$action", TraktCore.scrobbleBody(i, t, step.percent).toString()) }
        }
        if (play != null) { title = now; ids = nowIds } else { title = null; ids = null }
        current = play
    }

    private fun resolve(trakt: Trakt, t: TraktCore.Playing): JSONObject? {
        val now = System.currentTimeMillis()
        found[t.key]?.let { if (now < it.first) return it.second }
        if (found.size > 100) found.clear()
        return try {
            val kind = if (t.isEpisode) "show" else "movie"
            val years = if (!t.isEpisode && t.year > 0) "&years=${t.year}" else ""
            val r = TraktCore.match(JSONArray(trakt.get("/search/$kind?query=${URLEncoder.encode(t.name, "UTF-8")}&limit=5$years")), t)
            found[t.key] = now + 30 * 60_000L to r; r
        } catch (_: Exception) { found[t.key] = now + 2 * 60_000L to null; null }
    }

    /** Sessions that look like a film or an episode: playing or paused, at least 8 minutes long, not music. */
    private fun snapshots(): List<Snap> {
        val mgr = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager ?: return emptyList()
        val sessions = try { mgr.getActiveSessions(ComponentName(ctx, MediaListener::class.java)) } catch (_: SecurityException) { return emptyList() }
        return sessions.mapNotNull { mc ->
            if (mc.packageName == ctx.packageName) return@mapNotNull null
            val st = mc.playbackState ?: return@mapNotNull null
            val playing = st.state == PlaybackState.STATE_PLAYING
            if (!playing && st.state != PlaybackState.STATE_PAUSED) return@mapNotNull null
            val md = mc.metadata ?: return@mapNotNull null
            val dur = md.getLong(MediaMetadata.METADATA_KEY_DURATION)
            if (dur < 8 * 60_000L || !md.getString(MediaMetadata.METADATA_KEY_ALBUM).isNullOrEmpty()) return@mapNotNull null
            val name = md.getString(MediaMetadata.METADATA_KEY_TITLE) ?: md.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: return@mapNotNull null
            var pos = st.position
            if (playing) pos += ((SystemClock.elapsedRealtime() - st.lastPositionUpdateTime) * st.playbackSpeed).toLong()
            Snap(mc.packageName, name, md.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE).orEmpty(), pos.coerceIn(0, dur), dur, !playing)
        }
    }

    companion object {
        /** True when the user allowed this app in Android's notification access list. */
        fun hasAccess(c: Context): Boolean =
            Settings.Secure.getString(c.contentResolver, "enabled_notification_listeners").orEmpty().split(':').any { it.startsWith(c.packageName + "/") }
    }
}
