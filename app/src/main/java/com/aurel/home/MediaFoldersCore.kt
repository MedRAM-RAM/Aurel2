package com.aurel.home

import java.io.File

/**
 * Where downloads live while they run and where they are filed once finished. The default is
 * AurelMedia/Downloads and AurelMedia/<library>; the user can put either one anywhere.
 */
object MediaFoldersCore {
    const val BASE = "AurelMedia"
    const val DOWNLOADS = "Downloads"
    /** "Movies and shows" in Arabic: the folder Jellyfin and the Stremio addon read (Movies/ and Shows/ inside). */
    const val LIBRARY = "افلام ومسلسلات"

    fun defaultDownloads(base: File) = File(base, DOWNLOADS)
    fun defaultLibrary(base: File) = File(base, LIBRARY)

    /** Why [downloads] and [library] can't be used together, or null. The library may not sit inside Downloads (the organizer would scan it). */
    fun conflict(downloads: File, library: File): String? {
        val d = downloads.absoluteFile.normalize().path.trimEnd('/')
        val l = library.absoluteFile.normalize().path.trimEnd('/')
        return when {
            d == l -> "same"
            l.startsWith("$d/") -> "inside"
            else -> null
        }
    }

    /** What a library or downloads folder holds on [volumeRoot]: <root>/AurelMedia/<name>. */
    fun onVolume(volumeRoot: File, name: String) = File(File(volumeRoot, BASE), name)
}

/** Public trackers added to every torrent, so a torrent with few or dead trackers still finds peers. */
object TrackersCore {
    val DEFAULT = listOf(
        "udp://tracker.opentrackr.org:1337/announce", "udp://open.demonii.com:1337/announce",
        "udp://open.stealth.si:80/announce", "udp://exodus.desync.com:6969/announce",
        "udp://tracker.torrent.eu.org:451/announce", "udp://tracker.tiny-vps.com:6969/announce",
        "udp://explodie.org:6969/announce", "udp://tracker.dler.org:6969/announce",
        "udp://opentracker.io:6969/announce", "udp://tracker.moeking.me:6969/announce",
        "udp://open.tracker.cl:1337/announce", "udp://tracker.theoks.net:6969/announce",
        "udp://p4p.arenabg.com:1337/announce", "udp://tracker.bitsearch.to:1337/announce",
        "udp://tracker.filemail.com:6969/announce", "udp://tracker.internetwarriors.net:1337/announce",
        "udp://tracker.cyberia.is:6969/announce", "udp://tracker.openbittorrent.com:6969/announce",
        "udp://wepzone.net:6969/announce", "udp://movies.zsw.ca:6969/announce",
        "udp://retracker.lanta-net.ru:2710/announce", "udp://ipv4.tracker.harry.lu:80/announce",
        "https://tracker.tamersunion.org:443/announce", "https://tracker.gbitt.info:443/announce",
        "http://tracker.opentrackr.org:1337/announce", "http://tracker.gbitt.info:80/announce",
    )

    private fun key(t: String) = t.trim().lowercase().trimEnd('/')

    /** [link] with the default trackers it lacks; anything that is not a magnet link is returned as it is. */
    fun withTrackers(link: String, extra: List<String> = DEFAULT): String {
        if (!link.startsWith("magnet:", ignoreCase = true)) return link
        val have = Regex("[?&]tr=([^&]*)").findAll(link).map { key(runCatching { java.net.URLDecoder.decode(it.groupValues[1], "UTF-8") }.getOrDefault(it.groupValues[1])) }.toSet()
        return link + extra.filter { key(it) !in have }.joinToString("") { "&tr=" + java.net.URLEncoder.encode(it, "UTF-8") }
    }

    /** aria2's bt-tracker value. */
    fun ariaList(extra: List<String> = DEFAULT) = extra.joinToString(",")

    /** qBittorrent's add_trackers value: one tracker per line. */
    fun qbitList(extra: List<String> = DEFAULT) = extra.joinToString("\n")
}
