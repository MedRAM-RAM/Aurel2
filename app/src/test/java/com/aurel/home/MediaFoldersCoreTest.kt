package com.aurel.home

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class MediaFoldersCoreTest {
    private val base = File("/sdcard/AurelMedia")

    @Test fun defaultLayoutIsFourEnglishFolders() {
        val d = MediaFoldersCore.layout(base)
        assertEquals("/sdcard/AurelMedia/Downloads/Movies", d.downloadsMovies.path)
        assertEquals("/sdcard/AurelMedia/Downloads/Shows", d.downloadsShows.path)
        assertEquals("/sdcard/AurelMedia/Movies", d.movies.path)
        assertEquals("/sdcard/AurelMedia/Shows", d.shows.path)
        assertNull(d.conflict())
        // Everything sits where its parent puts it: one bind is enough.
        assertEquals(listOf("/sdcard/AurelMedia" to "/media"), d.binds())
    }

    @Test fun pickedFoldersAreBoundAndMapped() {
        val d = MediaFoldersCore.layout(base, shows = File("/storage/USB/AurelMedia/Shows"), dlShows = File("/storage/SD/AurelMedia/Downloads/Shows"))
        assertEquals(listOf("/sdcard/AurelMedia" to "/media", "/storage/SD/AurelMedia/Downloads/Shows" to "/media/Downloads/Shows", "/storage/USB/AurelMedia/Shows" to "/media/Shows"), d.binds())
        assertEquals("/storage/SD/AurelMedia/Downloads/Shows/X.S01/X.S01E01.mkv", d.hostPath("/media/Downloads/Shows/X.S01/X.S01E01.mkv"))
        assertEquals("/sdcard/AurelMedia/Downloads/Movies/Dune.mkv", d.hostPath("/media/Downloads/Movies/Dune.mkv"))
        assertEquals("/sdcard/AurelMedia/Downloads/Files/a.zip", d.hostPath("/media/Downloads/Files/a.zip"))
        assertEquals("/storage/USB/AurelMedia/Shows/X (2020)/Season 01/X S01E01.mkv", d.lib("Shows/X (2020)/Season 01/X S01E01.mkv").path)
        assertEquals("/sdcard/AurelMedia/Movies/Dune (2021)", d.lib("Movies/Dune (2021)").path)
        assertEquals("/etc/passwd", d.hostPath("/etc/passwd"))
    }

    @Test fun aKindMayBeInsideDownloadsButMustNotContainIt() {
        assertEquals("same", MediaFoldersCore.layout(base, dlMovies = File(base, "Downloads"), dlShows = File("/sd/Series")).conflict())
        assertEquals("same", MediaFoldersCore.layout(base, downloads = File("/sd/Files"), dlMovies = File("/sd"), dlShows = File("/usb/Series")).conflict())
    }

    @Test fun conflicts() {
        assertEquals("same", MediaFoldersCore.layout(base, shows = File("/sdcard/AurelMedia/Movies")).conflict())
        assertEquals("same", MediaFoldersCore.layout(base, dlShows = File("/sdcard/AurelMedia/Downloads/Movies/x")).conflict())
        assertEquals("library-in-downloads", MediaFoldersCore.layout(base, movies = File("/sdcard/AurelMedia/Downloads/Lib")).conflict())
        assertEquals("library-in-downloads", MediaFoldersCore.layout(base, dlMovies = File("/sdcard/AurelMedia/Movies/tmp")).conflict())
        assertNull(MediaFoldersCore.layout(base, movies = File("/storage/USB/Films")).conflict())
    }

    @Test fun kindBeforeDownload() {
        assertEquals("series", MediaFoldersCore.kindOf("The.Expanse.S02E05.1080p.WEB-DL"))
        assertEquals("series", MediaFoldersCore.kindOf("Breaking Bad Season 3 Complete 720p"))
        assertEquals("movie", MediaFoldersCore.kindOf("Dune.Part.Two.2024.2160p.WEB-DL"))
        assertEquals(MediaFoldersCore.GUEST_DL_SHOWS, DownloadsCore.dirFor(DownloadsCore.AUTO_DIR, "Show.S01E01.720p", true))
        assertEquals(MediaFoldersCore.GUEST_DL_MOVIES, DownloadsCore.dirFor(DownloadsCore.AUTO_DIR, "Arrival.2016.1080p.mkv", false))
        assertEquals(DownloadsCore.DEFAULT_DIR, DownloadsCore.dirFor(DownloadsCore.AUTO_DIR, "setup.zip", false))
        assertEquals("/media/Downloads/Music", DownloadsCore.dirFor("/media/Downloads/Music", "Show.S01E01", true))
    }

    @Test fun onVolume() = assertEquals("/storage/ABCD-1234/AurelMedia/Downloads/Shows", MediaFoldersCore.onVolume(File("/storage/ABCD-1234"), "Downloads/Shows").path)

    @Test fun trackersAddedToMagnetOnce() {
        val m = "magnet:?xt=urn:btih:abc&dn=x&tr=" + java.net.URLEncoder.encode("udp://tracker.opentrackr.org:1337/announce", "UTF-8")
        val out = TrackersCore.withTrackers(m)
        assertEquals(TrackersCore.DEFAULT.size, Regex("[?&]tr=").findAll(out).count())
        assertEquals(out, TrackersCore.withTrackers(out))
    }

    @Test fun otherLinksUntouched() = assertEquals("https://x/a.torrent", TrackersCore.withTrackers("https://x/a.torrent"))
}
