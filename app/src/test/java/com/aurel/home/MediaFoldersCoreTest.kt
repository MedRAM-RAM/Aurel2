package com.aurel.home

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class MediaFoldersCoreTest {
    @Test fun defaultsLiveUnderAurelMedia() {
        val base = File("/sdcard/AurelMedia")
        assertEquals("/sdcard/AurelMedia/Downloads", MediaFoldersCore.defaultDownloads(base).path)
        assertEquals("/sdcard/AurelMedia/افلام ومسلسلات", MediaFoldersCore.defaultLibrary(base).path)
        assertNull(MediaFoldersCore.conflict(MediaFoldersCore.defaultDownloads(base), MediaFoldersCore.defaultLibrary(base)))
    }

    @Test fun onVolume() = assertEquals("/storage/ABCD-1234/AurelMedia/Downloads", MediaFoldersCore.onVolume(File("/storage/ABCD-1234"), "Downloads").path)

    @Test fun conflicts() {
        assertEquals("same", MediaFoldersCore.conflict(File("/a/b"), File("/a/b/")))
        assertEquals("inside", MediaFoldersCore.conflict(File("/a/dl"), File("/a/dl/library")))
        assertNull(MediaFoldersCore.conflict(File("/a/library/Downloads"), File("/a/library")))
        assertNull(MediaFoldersCore.conflict(File("/a/dl2"), File("/a/dl")))
    }

    @Test fun trackersAddedToMagnetOnce() {
        val m = "magnet:?xt=urn:btih:abc&dn=x&tr=" + java.net.URLEncoder.encode("udp://tracker.opentrackr.org:1337/announce", "UTF-8")
        val out = TrackersCore.withTrackers(m)
        assertEquals(TrackersCore.DEFAULT.size, Regex("[?&]tr=").findAll(out).count())
        assertEquals(out, TrackersCore.withTrackers(out))
    }

    @Test fun otherLinksUntouched() = assertEquals("https://x/a.torrent", TrackersCore.withTrackers("https://x/a.torrent"))
}
