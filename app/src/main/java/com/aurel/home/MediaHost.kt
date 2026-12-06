package com.aurel.home

import android.content.Context
import org.json.JSONObject
import java.io.ByteArrayInputStream

/**
 * What runs inside [ServerService] for the media features: the [MediaEngine] (Discover, downloads,
 * organizer) and the Stremio library addon. The app's screens call the engine in-process through
 * [call]; there is no web dashboard and no port besides the library addon's.
 */
class MediaHost(private val ctx: Context) {
    private val cfg = Config(ctx)
    private val paths = Paths(ctx)
    val engine = MediaEngine(ctx, paths, Apps(ctx, paths), Alpine(ctx, paths))
    private val libraryAddon = LibraryAddon({ cfg.libraryAddonKey }, engine::mediaRoot)

    fun start() {
        instance = this
        engine.start()
        if (cfg.libraryAddon) startLibraryAddon()
    }

    fun stop() {
        if (instance === this) instance = null
        libraryAddon.stop()
        engine.stop()
    }

    val addonRunning get() = libraryAddon.running

    /** Null when it started; otherwise why not (usually the port is taken). */
    fun startLibraryAddon(): String? = try {
        libraryAddon.start(); null
    } catch (e: java.io.IOException) {
        Jobs.line("Stremio library addon could not start: ${e.message}"); "Port ${LibraryAddon.PORT} is in use"
    }

    fun stopLibraryAddon() = libraryAddon.stop()

    companion object {
        @Volatile var instance: MediaHost? = null
            private set

        /**
         * One call of the engine's API from a screen: [method] and [path] like "GET" "discover/search",
         * a query and an optional JSON body. Returns the answer; throws [MediaEngine.ApiError] with the
         * message to show. Blocking: run it off the UI thread.
         */
        fun call(ctx: Context, method: String, path: String, query: Map<String, String> = emptyMap(), body: JSONObject? = null): JSONObject {
            val engine = instance?.engine ?: throw MediaEngine.ApiError(503, ctx.getString(R.string.media_server_off))
            val bytes = (body ?: JSONObject()).toString().toByteArray()
            val r = Request(method, "/api/$path", query, emptyMap(), ByteArrayInputStream(bytes), bytes.size.toLong(), "127.0.0.1")
            val out = engine.handle(r, path.split('/').filter { it.isNotEmpty() })
            val json = runCatching { JSONObject(String(out.body)) }.getOrElse { JSONObject() }
            if (out.status >= 400) throw MediaEngine.ApiError(out.status, json.optString("error", "failed"))
            return json
        }
    }
}
