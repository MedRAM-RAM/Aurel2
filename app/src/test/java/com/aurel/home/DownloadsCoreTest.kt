package com.aurel.home

import com.aurel.home.DownloadsCore.Filter
import com.aurel.home.DownloadsCore.Item
import com.aurel.home.DownloadsCore.Kind
import com.aurel.home.DownloadsCore.LinkType
import com.aurel.home.DownloadsCore.State
import org.junit.Assert.*
import org.junit.Test

class DownloadsCoreTest {
    @Test fun preservesSignedUrlsAndCaseSensitivePaths() {
        val links = listOf("https://host/File+1.mkv?x=a,b;c", "https://host/file+1.mkv?x=a,b;c", "http://x/a")
        val parsed = DownloadsCore.parseLinks(links.joinToString("\n"))
        assertEquals(links, parsed.links.map { it.link })
        assertTrue(parsed.rejected.isEmpty())
        assertEquals("File+1.mkv", DownloadsCore.displayName(links.first()))
    }

    @Test fun rejectsInvalidHostsAndMagnets() {
        for (text in listOf("https:///missing.torrent", "ftp:///bad.name", "https://?key=secret", "magnet:?xt=urn:btih:123"))
            assertEquals(text, LinkType.INVALID, DownloadsCore.linkType(text))
    }

    @Test fun rateSupportsArabicDigitsAndRejectsOverflow() {
        assertEquals(1572864L, DownloadsCore.parseRate("١٫٥ MB/s"))
        assertEquals(512000L, DownloadsCore.parseRate("۵۰۰K"))
        assertNull(DownloadsCore.parseRate("999999999999999999999999G"))
    }

    @Test fun linkTypes() {
        assertEquals(LinkType.MAGNET, DownloadsCore.linkType("magnet:?xt=urn:btih:c12fe1c06bba254a9dc9f519b335aa7c1367a88a&dn=Ubuntu"))
        assertEquals(LinkType.INFO_HASH, DownloadsCore.linkType("c12fe1c06bba254a9dc9f519b335aa7c1367a88a"))
        assertEquals(LinkType.TORRENT_URL, DownloadsCore.linkType("https://example.org/files/a.torrent?token=1"))
        assertEquals(LinkType.METALINK_URL, DownloadsCore.linkType("http://example.org/x.meta4"))
        assertEquals(LinkType.HTTP, DownloadsCore.linkType("https://example.org/movie.mkv"))
        assertEquals(LinkType.FTP, DownloadsCore.linkType("ftp://example.org/pub/a.iso"))
        assertEquals(LinkType.SFTP, DownloadsCore.linkType("sftp://example.org/a.iso"))
        assertEquals(LinkType.INVALID, DownloadsCore.linkType("hello world"))
        assertEquals(LinkType.INVALID, DownloadsCore.linkType("magnet:?dn=NoHash"))
        assertEquals(Kind.TORRENT, DownloadsCore.kindOf(LinkType.MAGNET)); assertEquals(Kind.HTTP, DownloadsCore.kindOf(LinkType.FTP))
    }

    @Test fun pastedTextBecomesLinks() {
        val p = DownloadsCore.parseLinks("""
            https://example.org/a.mkv
            HTTPS://example.org/a.mkv, <https://example.org/b.zip>
            c12fe1c06bba254a9dc9f519b335aa7c1367a88a
            not a link
        """.trimIndent())
        assertEquals(listOf("https://example.org/a.mkv", "https://example.org/b.zip", "magnet:?xt=urn:btih:c12fe1c06bba254a9dc9f519b335aa7c1367a88a"), p.links.map { it.link })
        assertEquals(LinkType.MAGNET, p.links.last().type)
        assertEquals(listOf("not", "a", "link"), p.rejected)
    }

    @Test fun namesFromLinks() {
        assertEquals("Ubuntu 24.04", DownloadsCore.displayName("magnet:?xt=urn:btih:c12fe1c06bba254a9dc9f519b335aa7c1367a88a&dn=Ubuntu+24.04"))
        assertEquals("my movie.mkv", DownloadsCore.displayName("https://example.org/dl/my%20movie.mkv?x=1"))
        assertEquals("example.org", DownloadsCore.displayName("https://example.org/"))
        assertEquals("a b c", DownloadsCore.safeFileName("a/b:c"))
        assertNull(DownloadsCore.safeFileName(" .. "))
    }

    @Test fun statesOfBothClients() {
        assertEquals(State.ACTIVE, DownloadsCore.ariaState("active", false))
        assertEquals(State.SEEDING, DownloadsCore.ariaState("active", true))
        assertEquals(State.METADATA, DownloadsCore.ariaState("active", false, hasMetadata = false))
        assertEquals(State.CHECKING, DownloadsCore.ariaState("active", false, verifying = true))
        assertEquals(State.ERROR, DownloadsCore.ariaState("error", false))
        assertEquals(State.PAUSED, DownloadsCore.qbitState("stoppedDL"))
        assertEquals(State.COMPLETE, DownloadsCore.qbitState("pausedUP"))
        assertEquals(State.SEEDING, DownloadsCore.qbitState("stalledUP"))
        assertEquals(State.ACTIVE, DownloadsCore.qbitState("stalledDL"))
        assertEquals(State.ERROR, DownloadsCore.qbitState("missingFiles"))
    }

    @Test fun foldersStayUnderMedia() {
        assertEquals("/media/Downloads/Movies", DownloadsCore.cleanDir("/media/Downloads/Movies/"))
        assertEquals(DownloadsCore.DEFAULT_DIR, DownloadsCore.cleanDir("/etc"))
        assertEquals(DownloadsCore.DEFAULT_DIR, DownloadsCore.cleanDir("/media/../etc"))
        assertEquals(DownloadsCore.DEFAULT_DIR, DownloadsCore.cleanDir(""))
    }

    @Test fun rates() {
        assertEquals(2L shl 20, DownloadsCore.parseRate("2M"))
        assertEquals(500L shl 10, DownloadsCore.parseRate("500k"))
        assertEquals(800L shl 10, DownloadsCore.parseRate("800"))
        assertEquals((1.5 * (1 shl 20)).toLong(), DownloadsCore.parseRate("1,5 MB/s"))
        assertEquals(0L, DownloadsCore.parseRate(""))
        assertNull(DownloadsCore.parseRate("fast"))
    }

    @Test fun readableNumbers() {
        assertEquals("1.50 GB", DownloadsCore.sizeText(1610612736))
        assertEquals("820.0 MB", DownloadsCore.sizeText(859832320))
        assertEquals("0 KB/s", DownloadsCore.speedText(0))
        assertEquals("45 s", DownloadsCore.etaText(45)); assertEquals("12 min", DownloadsCore.etaText(720))
        assertEquals("3 h 20 min", DownloadsCore.etaText(12000)); assertEquals("2 d 4 h", DownloadsCore.etaText(2 * 86400 + 4 * 3600)); assertEquals("", DownloadsCore.etaText(-1))
    }

    private fun item(n: String, s: State, size: Long = 100, done: Long = 0, speed: Long = 0, q: Int = 0) =
        Item("aria2", n, n, Kind.HTTP, s, size, done, speed, queue = q)

    @Test fun listsFilterSortAndCount() {
        val all = listOf(item("b", State.ACTIVE, 200, 50, 10, 1), item("a", State.COMPLETE, 100, 100), item("c", State.WAITING, q = 2), item("d", State.PAUSED), item("e", State.ERROR))
        assertEquals(listOf("b", "c"), DownloadsCore.filter(all, Filter.ACTIVE, "").map { it.name })
        assertEquals(listOf("a"), DownloadsCore.filter(all, Filter.DONE, "").map { it.name })
        assertEquals(listOf("b"), DownloadsCore.filter(all, Filter.ALL, " B ").map { it.name })
        assertEquals(listOf("b", "c", "d", "e", "a"), DownloadsCore.sort(all, DownloadsCore.Sort.QUEUE).map { it.name })
        assertEquals(2, DownloadsCore.counts(all).getValue(Filter.ACTIVE)); assertEquals(1, DownloadsCore.counts(all).getValue(Filter.FAILED))
        val t = DownloadsCore.totals(all)
        assertEquals(10, t.down); assertEquals(1, t.active); assertEquals(1, t.waiting); assertEquals(3, t.stopped)
        assertEquals(25, all[0].percent); assertEquals(100, all[1].percent)
    }
}
