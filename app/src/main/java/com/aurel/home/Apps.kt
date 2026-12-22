package com.aurel.home

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * An installable app from assets/apps.json. Scripts and [run] execute inside Alpine, where /media holds
 * the media folders (see [MediaFolders]).
 */
class AppDef(
    val id: String,
    val name: String,
    val description: String,
    val port: Int,
    val size: String,
    val install: String,
    val uninstall: String,
    /** Paths in Alpine with the app's settings and database, wiped by "clear data". */
    val data: List<String>,
    val run: List<String>,
    val env: Map<String, String>,
    /** A log line worth surfacing, with the interesting part (a generated password) as its first group. */
    val noticePattern: Regex?,
    /** The Alpine packages an update brings; the first one's version is the app's. */
    val packages: List<String>,
    /** Whether the app has a page to open at http://<host>:<port>. */
    val openable: Boolean = true,
)

/** The app directory: what can be installed, and what is. */
class Apps(ctx: Context, private val paths: Paths) {
    val catalog: List<AppDef> = ctx.assets.open("apps.json").bufferedReader().use { parse(it.readText()) }

    private val dir = File(paths.root, "apps").also { it.mkdirs() }

    fun isInstalled(app: AppDef) = File(dir, app.id).exists()

    fun installed() = catalog.filter(::isInstalled)

    fun markInstalled(app: AppDef, on: Boolean) {
        val marker = File(dir, app.id)
        if (on) marker.writeText("") else marker.delete()
    }

    companion object {
        fun parse(json: String): List<AppDef> {
            val arr = JSONArray(json)
            return (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                AppDef(
                    id = o.getString("id"),
                    name = o.getString("name"),
                    description = o.getString("description"),
                    port = o.getInt("port"),
                    size = o.optString("size"),
                    install = o.getString("install"),
                    uninstall = o.optString("uninstall", "true"),
                    data = o.optJSONArray("data")?.strings().orEmpty(),
                    run = o.getJSONArray("run").let { a -> (0 until a.length()).map(a::getString) },
                    env = o.optJSONObject("env")?.toMap().orEmpty(),
                    noticePattern = o.optJSONObject("notice")?.getString("pattern")?.let(::Regex),
                    packages = o.getJSONObject("update").getJSONArray("packages").strings(),
                    openable = o.optBoolean("openable", true),
                )
            }
        }

        private fun JSONArray.strings() = (0 until length()).map(::getString)

        private fun JSONObject.toMap(): Map<String, String> = keys().asSequence().associateWith(::getString)

        /** Alpine's name for the CPU the app runs as. */
        fun archFor(nativeLibDir: File) = when (nativeLibDir.name) {
            "arm64" -> "arm64"
            "arm" -> "arm"
            "x86_64" -> "amd64"
            else -> throw java.io.IOException("unsupported CPU ${nativeLibDir.name}")
        }
    }
}
