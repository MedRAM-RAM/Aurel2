package com.aurel.home

import android.content.Context
import android.os.Environment
import java.io.File

/**
 * Resolves the media folders ([MediaDirs]). Each one is the user's choice, else its default under the base:
 * the folder an older version used when it already holds media (so nothing is left behind), else AurelMedia.
 */
class MediaFolders(private val ctx: Context, private val cfg: Config, private val apps: Apps, private val alpine: Alpine) {
    enum class Kind(val key: String, val sub: String) {
        DL_MOVIES("dl_movies", "Downloads/Movies"), DL_SHOWS("dl_shows", "Downloads/Shows"),
        MOVIES("movies", "Movies"), SHOWS("shows", "Shows"),
    }

    /** A folder from before AurelMedia that already holds media, or null for a fresh install. */
    private fun legacy(): File? {
        val app = apps.catalog.firstOrNull { it.storageKey == "Media" }
        app?.let { cfg.storageDir(it) }?.let { return File(it) }
        val inside = File(alpine.root, "media")
        return inside.takeIf { r -> listOf("Movies", "Shows", "Downloads").any { File(r, it).list()?.isNotEmpty() == true } }
    }

    /** The default AurelMedia folder: on shared storage with file access, else in the app's own external folder. */
    @Suppress("DEPRECATION")
    fun aurelMedia(): File {
        val parent = if (Storage.hasAccess(ctx)) Environment.getExternalStorageDirectory() else (ctx.getExternalFilesDir(null) ?: ctx.filesDir)
        return File(parent, MediaFoldersCore.BASE)
    }

    fun base(): File = legacy() ?: aurelMedia().also(::migrateOldLibrary)

    fun dirs(): MediaDirs {
        val b = base()
        fun pick(k: Kind) = cfg.mediaFolder(k.key)?.let(::File)
        return MediaFoldersCore.layout(b, cfg.downloadsFolder?.let(::File), pick(Kind.DL_MOVIES), pick(Kind.DL_SHOWS), pick(Kind.MOVIES), pick(Kind.SHOWS))
    }

    /** The default folder for [k], as if the user had picked nothing. */
    fun default(k: Kind): File = MediaFoldersCore.layout(base()).let {
        when (k) { Kind.DL_MOVIES -> it.downloadsMovies; Kind.DL_SHOWS -> it.downloadsShows; Kind.MOVIES -> it.movies; Kind.SHOWS -> it.shows }
    }

    fun current(k: Kind): File = dirs().let {
        when (k) { Kind.DL_MOVIES -> it.downloadsMovies; Kind.DL_SHOWS -> it.downloadsShows; Kind.MOVIES -> it.movies; Kind.SHOWS -> it.shows }
    }

    /** The binds for Alpine, after creating every folder. */
    fun binds(): List<Pair<String, String>> {
        val d = dirs()
        d.guestMap().forEach { it.second.mkdirs() }
        if (d.base == File(alpine.root, "media") && d.binds().size == 1) return emptyList()
        return d.binds()
    }

    /** Version 1.4.0 kept the library in AurelMedia/<arabic name>/Movies and /Shows: move them up, same drive, so it is a rename. */
    private fun migrateOldLibrary(base: File) {
        val old = File(base, MediaFoldersCore.OLD_LIBRARY)
        if (!old.isDirectory) return
        for (top in listOf(OrganizerCore.MOVIES, OrganizerCore.SHOWS)) {
            val from = File(old, top); val to = File(base, top)
            if (!from.isDirectory) continue
            if (!to.exists()) { from.renameTo(to); continue }
            from.listFiles()?.forEach { f -> val t = File(to, f.name); if (!t.exists()) f.renameTo(t) }
            if (from.list()?.isEmpty() == true) from.delete()
        }
        if (old.list()?.isEmpty() == true) old.delete()
    }
}
