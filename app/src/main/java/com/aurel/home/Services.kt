package com.aurel.home

import android.content.Context
import java.io.File

/** A daemon to supervise: its argv, extra environment and, if not the home folder, its working directory. */
class Spec(val name: String, val command: List<String>, val env: Map<String, String> = emptyMap(), val workdir: File? = null)

object Services {
    private const val WAIT_FOR_DIR =
        "[ -d \"\$1\" ] && [ -w \"\$1\" ] || " +
            "{ echo \"Storage \$1 is not available (card or drive removed?)\"; exit 1; }; shift; exec \"\$@\""

    /**
     * Checked on every (re)start, so an app whose card was removed waits for it to come back
     * instead of writing somewhere else.
     */
    private fun waitFor(dir: String?, command: List<String>) =
        if (dir == null) command else listOf("/system/bin/sh", "-c", WAIT_FOR_DIR, "sh", dir) + command

    fun enabled(ctx: Context, p: Paths, c: Config): List<Spec> = buildList {
        val alpine = Alpine(ctx, p)
        if (alpine.installed) {
            val procEnv = alpine.processEnv()
            val apps = Apps(ctx, p)
            val media = MediaFolders(ctx, c, apps, alpine)
            for (app in apps.installed().filterNot { c.isDisabled(it.id) }) {
                val dir = app.storagePath?.let { if (app.storageKey == "Media") media.dirs().base.path else c.storageDir(app) }
                val binds = if (app.storageKey == "Media") media.binds() else if (dir != null) listOf(dir to app.storagePath!!) else emptyList()
                add(Spec(app.id, waitFor(dir, alpine.command(app.run, app.env, binds)), procEnv))
            }
        }
    }
}
