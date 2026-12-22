package com.aurel.home

import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * The library on disk, read once and shared by the trackers, the screens and the Stremio addon. It is read
 * again after Aurel changes something ([changed]) and every few minutes for what was changed elsewhere;
 * what a file name means is remembered, so reading again only lists folders.
 */
class Library(private val dirs: () -> MediaDirs) {
    @Volatile private var cache: Triple<Long, MediaDirs, List<LibraryIndex.Item>>? = null
    private val names = ConcurrentHashMap<String, List<String>>()

    fun changed() { cache = null }

    fun items(maxAgeMs: Long = 5 * 60_000): List<LibraryIndex.Item> {
        val d = dirs()
        cache?.takeIf { System.currentTimeMillis() - it.first < maxAgeMs && it.second == d }?.let { return it.third }
        return synchronized(this) {
            cache?.takeIf { System.currentTimeMillis() - it.first < maxAgeMs && it.second == d }?.third ?: run {
                val at = System.currentTimeMillis()
                LibraryIndex.scan(d.movies, d.shows) { f -> names.getOrPut(f.path) { LibraryIndex.episodeKeys(f) } }.also { cache = Triple(at, d, it) }
            }
        }
    }

    fun find(type: String, id: String, name: String = "", year: Int? = null): LibraryIndex.Item? = LibraryIndex.find(items(), type, id, name, year)

    /** Deletes a movie or a show, or one season or episode of it, with the subtitles beside each video. Returns the bytes freed. */
    fun delete(item: LibraryIndex.Item, season: Int? = null, episode: Int? = null): Long {
        val d = dirs(); val top = if (item.type == "series") d.shows else d.movies
        if (item.folder.parentFile?.absoluteFile?.normalize() != top.absoluteFile.normalize()) throw IOException("Not a library folder: ${item.folder.path}")
        try {
            if (season == null) {
                val size = item.folder.walkBottomUp().filter { it.isFile }.sumOf { it.length() }
                if (!item.folder.deleteRecursively()) throw IOException("Could not delete all of ${item.folder.name}")
                return size
            }
            var freed = 0L
            for (f in item.videos.filterKeys { k -> k.substringBefore(':') == "$season" && (episode == null || k.substringAfter(':') == "$episode") }.values.distinct()) {
                val size = f.length(); val stem = f.name.substringBeforeLast('.') + "."
                if (!f.delete()) throw IOException("Could not delete ${f.name}")
                freed += size
                f.parentFile?.listFiles { x -> x.isFile && x.name.startsWith(stem) && !MediaNameCore.isVideo(x.name) }?.forEach { it.delete() }
                LibraryFiles.pruneParents(f, setOf(top.absoluteFile.normalize()))
            }
            return freed
        } finally { changed() }
    }

    /** Gives a title's folder the name of what it really is, which is what Jellyfin goes by. Returns the new folder. */
    fun rename(item: LibraryIndex.Item, id: OrganizerCore.Identity): File {
        val to = File(item.folder.parentFile, OrganizerCore.folderName(id))
        if (to == item.folder) return to
        if (to.exists()) throw IOException("${to.name} is already in the library")
        if (!item.folder.renameTo(to)) throw IOException("Could not rename ${item.folder.name}")
        changed()
        return to
    }
}
