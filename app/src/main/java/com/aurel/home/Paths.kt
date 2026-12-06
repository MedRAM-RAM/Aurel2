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
 * they are usable from shells.
 */
class Paths(ctx: Context) {
    val libDir = File(ctx.applicationInfo.nativeLibraryDir)
    val root: File = ctx.filesDir
    val bin = File(root, "bin")
    val etc = File(root, "etc")
    val logs = File(root, "logs")
    val home = File(root, "home")
    val tmp: File = ctx.cacheDir
    /** Commands typed in the phone's shell ("<unix time> <command>"), see [writeShellRc]. */
    val shellHistory = File(home, ".shell_history")
    private val shellRc = File(etc, "mkshrc")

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

    /**
     * Startup file for interactive SSH shells (mksh reads $ENV). Defines `alpine`, which opens
     * a shell inside Alpine, keeps a history of typed commands, then sources the user's own
     * ~/.mkshrc.
     */
    fun writeShellRc(alpineShell: String?, alpineRun: String?) {
        val missing = "echo \"Alpine is not installed yet: install an app from the Apps screen.\""
        trimHistory()
        shellRc.writeText(
            "alias alpine='${alpineShell ?: missing}'\n" +
                // A function rather than an alias, so `ssh phone torrent …` works too.
                "torrent() { ${alpineRun?.let { "$it /usr/local/bin/torrent \"\$@\"" } ?: missing}; }\n" +
                HISTORY_HOOK +
                "[ -f \"\$HOME/.mkshrc\" ] && . \"\$HOME/.mkshrc\"\n"
        )
    }

    /** Keeps the shell history file short; it only ever grows otherwise. */
    private fun trimHistory() {
        if (shellHistory.length() < 256 * 1024) return
        val lines = shellHistory.readLines()
        shellHistory.writeText(lines.takeLast(1000).joinToString("\n", postfix = "\n"))
    }

    /** Environment shared by every daemon (on top of the app's own). */
    fun env(): Map<String, String> = mapOf(
        "HOME" to home.path,
        "TMPDIR" to tmp.path,
        "PATH" to "${bin.path}:/system/bin:/system/xbin",
        "SHELL" to "/system/bin/sh",
        "ENV" to shellRc.path,
        "LANG" to "C.UTF-8",
        "XDG_CONFIG_HOME" to "${home.path}/.config",
        "XDG_DATA_HOME" to "${home.path}/.local/share",
    )

    companion object {
        /**
         * Android's mksh has no history file, so the prompt records the last command: ${|…;}
         * runs in the shell itself, so remembering the previous entry costs no process.
         */
        private val HISTORY_HOOK = """
            _aurel_history() {
            	REPLY=
            	typeset c
            	c=${'$'}(fc -ln -1 2>/dev/null) || return 0
            	c=${'$'}{c#${'$'}'\t'}
            	[[ -n ${'$'}c && ${'$'}c != "${'$'}_aurel_last" ]] || return 0
            	_aurel_last=${'$'}c
            	print -r -- "${'$'}{EPOCHREALTIME%.*} ${'$'}c" >> "${'$'}HOME/.shell_history"
            }
            [[ -o interactive ]] && PS1='${'$'}{|_aurel_history;}'"${'$'}PS1"
        """.trimIndent() + "\n"

        /** Command name to bundled binary. */
        val TOOLS = mapOf("proot" to "proot")
    }
}
