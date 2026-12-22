package com.aurel.home

import java.io.File
import java.io.IOException

/** Filesystem operations shared by automatic imports, manual replacements and undo. */
internal object LibraryFiles {
    fun copy(src: File, dest: File) {
        val dir = dest.parentFile!!
        val size = src.length()
        val free = dir.usableSpace
        if (free < size + (64L shl 20))
            throw IOException("Not enough space in ${dir.path}: needs ${DownloadsCore.sizeText(size)}, ${DownloadsCore.sizeText(free)} free")
        val part = File.createTempFile(".aurel-", ".part", dir)
        try {
            val copied = src.inputStream().use { input ->
                part.outputStream().use { out -> input.copyTo(out, 256 * 1024) }
            }
            if (copied != size || part.length() != size || src.length() != size)
                throw IOException("Incomplete copy of ${src.name}")
            part.setLastModified(src.lastModified())
            if (dest.exists() || !part.renameTo(dest)) throw IOException("Could not write ${dest.name}")
        } finally {
            part.delete()
        }
    }

    /** Keep the previous library entry in place if installing its replacement fails. */
    fun replace(old: File, trash: File, install: () -> String): String {
        trash.parentFile!!.mkdirs()
        if (trash.exists() || !old.renameTo(trash)) throw IOException("Could not set aside ${old.name}")
        try {
            return install()
        } catch (e: Exception) {
            if (old.exists() || !trash.renameTo(old))
                throw IOException("Could not restore ${old.name}. Previous file kept at ${trash.path}", e)
            throw e
        }
    }

    /** A link or copy can be the only copy left after a torrent was cleaned up. */
    fun undoTransfer(src: File, dest: File, moved: Boolean) {
        if (!dest.isFile) throw IOException("Missing library file: ${dest.name}")
        if (!src.exists()) {
            src.parentFile!!.mkdirs()
            if (dest.renameTo(src)) return
            copy(dest, src)
        } else if (moved || !src.isFile || src.length() != dest.length() || !sameContents(src, dest)) {
            throw IOException("Another file is at ${src.path}")
        }
        if (!dest.delete()) throw IOException("Could not remove ${dest.name}")
    }

    private fun sameContents(a: File, b: File): Boolean {
        if (java.nio.file.Files.isSameFile(a.toPath(), b.toPath())) return true
        val left = ByteArray(128 * 1024)
        val right = ByteArray(left.size)
        a.inputStream().use { x ->
            b.inputStream().use { y ->
                while (true) {
                    val n = x.read(left)
                    if (y.read(right) != n) return false
                    if (n < 0) return true
                    if (!left.contentEquals(right)) return false
                }
            }
        }
    }

    /** Only prune empty parents of a moved file, never unrelated download folders or their contents. */
    fun pruneParents(source: File, roots: Set<File>) {
        var dir = source.absoluteFile.normalize().parentFile ?: return
        if (roots.none { dir.startsWith(it) }) return
        while (dir !in roots && dir.list()?.isEmpty() == true && dir.delete()) {
            dir = dir.parentFile ?: return
        }
    }
}
