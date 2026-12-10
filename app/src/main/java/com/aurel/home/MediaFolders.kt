package com.aurel.home

import android.content.Context
import android.os.Environment
import java.io.File

/**
 * Resolves the two media folders. Order: the user's choice, then the folder an older version used
 * (so existing downloads and libraries stay where they are), then AurelMedia (see [MediaFoldersCore]).
 * Alpine sees the library as /media and the downloads as /media/Downloads.
 */
class MediaFolders(private val ctx: Context, private val cfg: Config, private val apps: Apps, private val alpine: Alpine) {
    /** A folder from before these settings existed that already holds media, or null for a fresh install. */
    private fun legacy(): File? {
        val app = apps.catalog.firstOrNull { it.storageKey == "Media" }
        app?.let { cfg.storageDir(it) }?.let { return File(it) }
        val inside = File(alpine.root, "media")
        return inside.takeIf { r -> listOf("Movies", "Shows", "Downloads").any { File(r, it).list()?.isNotEmpty() == true } }
    }

    /** The default AurelMedia folder: on shared storage with file access, else in the app's own external folder. */
    @Suppress("DEPRECATION")
    fun base(): File {
        val parent = if (Storage.hasAccess(ctx)) Environment.getExternalStorageDirectory() else (ctx.getExternalFilesDir(null) ?: ctx.filesDir)
        return File(parent, MediaFoldersCore.BASE)
    }

    fun library(): File = cfg.libraryFolder?.let(::File) ?: legacy() ?: MediaFoldersCore.defaultLibrary(base())
    fun downloads(): File = cfg.downloadsFolder?.let(::File) ?: legacy()?.let { File(it, MediaFoldersCore.DOWNLOADS) } ?: MediaFoldersCore.defaultDownloads(base())

    /** The same mapping as the guest sees it, as proot binds (host to guest); empty while everything is inside Alpine. */
    fun binds(): List<Pair<String, String>> {
        val lib = library(); val dl = downloads()
        lib.mkdirs(); dl.mkdirs()
        if (lib == File(alpine.root, "media") && dl == File(lib, MediaFoldersCore.DOWNLOADS)) return emptyList()
        return listOf(lib.path to "/media", dl.path to "/media/${MediaFoldersCore.DOWNLOADS}")
    }
}
