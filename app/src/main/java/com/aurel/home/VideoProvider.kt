package com.aurel.home

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileNotFoundException

/**
 * Lets the phone's video players read a file of the library, one address at a time: the provider is not
 * exported, so only an address Aurel hands over ([play]) can be opened, read-only.
 */
class VideoProvider : ContentProvider() {
    override fun onCreate() = true

    /** The file behind [uri], only if it is a video or a subtitle inside the library. */
    private fun file(uri: Uri): File {
        val f = File(uri.path.orEmpty()).canonicalFile
        val dirs = MediaHost.dirs(context!!)
        val inside = listOf(dirs.movies, dirs.shows).any { f.startsWith(it.canonicalFile) }
        if (!inside || !f.isFile || !(MediaNameCore.isVideo(f.name) || MediaNameCore.isSubtitle(f.name))) throw FileNotFoundException(uri.lastPathSegment)
        return f
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("Read only")
        return ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String = type(uri.lastPathSegment.orEmpty())

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, order: String?): Cursor {
        val f = file(uri)
        val columns = (projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).filter { it == OpenableColumns.DISPLAY_NAME || it == OpenableColumns.SIZE }
        return MatrixCursor(columns.toTypedArray(), 1).apply { addRow(columns.map { if (it == OpenableColumns.SIZE) f.length() else f.name }) }
    }

    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0

    companion object {
        private fun type(name: String) = MimeTypeMap.getSingleton().getMimeTypeFromExtension(MediaNameCore.extension(name)) ?: if (MediaNameCore.isVideo(name)) "video/x-matroska" else "application/x-subrip"

        private fun uri(ctx: Context, f: File): Uri = Uri.Builder().scheme("content").authority("${ctx.packageName}.video").path(f.canonicalPath).build()

        /** Opens [video] in a player of the user's choice, with the subtitles beside it for the players that take them. */
        fun play(ctx: Context, video: File, title: String) {
            val subs = LibraryIndex.subtitles(video).map { uri(ctx, it) }
            val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri(ctx, video), type(video.name).takeIf { it.startsWith("video/") } ?: "video/*")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).putExtra("title", title)
            if (subs.isNotEmpty()) {
                i.putExtra("subs", subs.toTypedArray()) // MX Player and players that follow it
                i.putExtra("subtitles_location", subs[0].toString()) // VLC
                i.clipData = android.content.ClipData.newRawUri(null, i.data).apply { subs.forEach { addItem(android.content.ClipData.Item(it)) } }
            }
            ctx.startActivity(Intent.createChooser(i, title))
        }
    }
}
