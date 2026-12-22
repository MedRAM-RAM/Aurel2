package com.aurel.home

import android.content.Context
import android.system.ErrnoException
import android.system.Os
import java.io.File

/**
 * On-device filesystem layout.
 *
 * Daemons ship inside the APK as lib<name>.so and run from nativeLibraryDir, the only place
 * an app targeting SDK >= 29 may exec from. [bin] holds symlinks with their real names so
 * they are found on the PATH.
 */
class Paths(ctx: Context) {
    val libDir = File(ctx.applicationInfo.nativeLibraryDir)
    val root: File = ctx.filesDir
    val bin = File(root, "bin")
    val etc = File(root, "etc")
    val logs = File(root, "logs")
    val home = File(root, "home")
    val tmp: File = ctx.cacheDir

    fun exe(name: String) = File(libDir, "lib$name.so").path

    fun ensure() {
        for (dir in listOf(bin, etc, logs, home)) dir.mkdirs()
        // nativeLibraryDir changes on every app update, so always recreate the links.
        for ((name, lib) in TOOLS) {
            val link = File(bin, name)
            link.delete()
            try {
                Os.symlink(exe(lib), link.path)
            } catch (_: ErrnoException) {
            }
        }
    }

    /** Environment shared by every daemon (on top of the app's own). */
    fun env(): Map<String, String> = mapOf(
        "HOME" to home.path,
        "TMPDIR" to tmp.path,
        "PATH" to "${bin.path}:/system/bin:/system/xbin",
        "SHELL" to "/system/bin/sh",
        "LANG" to "C.UTF-8",
        "XDG_CONFIG_HOME" to "${home.path}/.config",
        "XDG_DATA_HOME" to "${home.path}/.local/share",
    )

    companion object {
        /** Command name to bundled binary. */
        val TOOLS = mapOf("proot" to "proot")
    }
}
