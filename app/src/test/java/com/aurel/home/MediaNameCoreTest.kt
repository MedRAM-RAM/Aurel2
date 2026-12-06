package com.aurel.home

import org.junit.Assert.*
import org.junit.Test

class MediaNameCoreTest {
    private fun p(name: String, parent: String? = null) = MediaNameCore.parse(name, parent)

    @Test fun moviesWithYearAndQuality() {
        val a = p("Dune.Part.Two.2024.2160p.WEB-DL.DDP5.1.Atmos.DV.HDR.H.265-FLUX.mkv")
        assertEquals("Dune Part Two", a.title); assertEquals(2024, a.year); assertFalse(a.isSeries)
        assertEquals(2160, a.quality.resolution); assertEquals("WEB-DL", a.quality.source); assertEquals("x265", a.quality.codec); assertTrue(a.quality.hdr)
        val b = p("The Matrix (1999) [1080p] [BluRay] [5.1] [YTS.MX].mp4")
        assertEquals("The Matrix", b.title); assertEquals(1999, b.year); assertEquals("BluRay", b.quality.source)
        assertEquals(1080, b.quality.resolution)
    }

    @Test fun yearsThatAreTitles() {
        assertEquals("1917" to 2019, p("1917.2019.1080p.BluRay.x264.mkv").let { it.title to it.year })
        assertEquals("2012" to null, p("2012.1080p.BluRay.mkv").let { it.title to it.year })
        assertEquals("Blade Runner 2049" to 2017, p("Blade.Runner.2049.2017.720p.mkv").let { it.title to it.year })
    }

    @Test fun groupsAndWebsitesAreStripped() {
        assertEquals("Oppenheimer", p("[TGx] Oppenheimer (2023) 1080p.mkv").title)
        assertEquals("Oppenheimer", p("www.Torrenting.com - Oppenheimer.2023.1080p.mkv").title)
        assertEquals("Inception", p("[ www.UIndex.org ] - Inception 2010 720p.mkv").title)
    }

    @Test fun episodes() {
        val a = p("The.Expanse.S02E05.1080p.WEB-DL.x265-GRP.mkv")
        assertEquals("The Expanse", a.title); assertEquals(2, a.season); assertEquals(listOf(5), a.episodes)
        assertEquals(listOf(1, 2), p("Show.S01E01E02.720p.mkv").episodes)
        assertEquals(listOf(1, 2, 3), p("Show.S01E01-E03.720p.mkv").episodes)
        assertEquals(listOf(4, 5), p("Show S03E04-05 1080p.mkv").episodes)
        assertEquals(3 to listOf(7), p("Show.3x07.HDTV.avi").let { it.season to it.episodes })
        assertEquals(1 to listOf(2), p("Show Season 1 Episode 2.mp4").let { it.season to it.episodes })
        val y = p("Doctor.Who.2005.S13E01.720p.mkv")
        assertEquals("Doctor Who", y.title); assertEquals(2005, y.year); assertEquals(13, y.season)
        assertFalse(p("Movie.1920x1080.mkv").isSeries)
    }

    @Test fun seasonPacksAndEpisodesNamedByNumber() {
        val pack = p("Breaking.Bad.S03.1080p.BluRay.x264-ROVERS")
        assertTrue(pack.isSeasonPack); assertEquals(3, pack.season); assertEquals("Breaking Bad", pack.title)
        assertTrue(p("Friends Complete Series 1080p").multiSeason)
        assertTrue(p("The Office S01-S09 720p").isSeasonPack)
        val e = p("E05.mkv", "Breaking.Bad.S03.1080p.BluRay.x264-ROVERS")
        assertEquals("Breaking Bad", e.title); assertEquals(3, e.season); assertEquals(listOf(5), e.episodes)
        assertEquals(1080, e.quality.resolution)
        val n = p("07 - Phoenix.mkv", "Breaking Bad Season 2")
        assertEquals("Breaking Bad", n.title); assertEquals(2, n.season); assertEquals(listOf(7), n.episodes)
        val inPack = p("Breaking.Bad.S03E02.Caballo.sin.Nombre.mkv", "Breaking.Bad.S03.1080p")
        assertEquals("Breaking Bad", inPack.title); assertEquals(listOf(2), inPack.episodes)
    }

    @Test fun movieInNamedFolder() {
        val m = p("movie.mkv", "Arrival.2016.1080p.BluRay.x264")
        assertEquals("Arrival", m.title); assertEquals(2016, m.year)
    }

    @Test fun qualityScoresOrderSensibly() {
        val cam = MediaNameCore.quality("Movie 2024 HDCAM 1080p")
        val web = MediaNameCore.quality("Movie 2024 720p WEBRip")
        val uhd = MediaNameCore.quality("Movie 2024 2160p BluRay REMUX")
        assertTrue(cam.score < web.score); assertTrue(web.score < uhd.score)
        assertEquals("4K REMUX", uhd.label)
    }

    @Test fun normalizeIgnoresCaseAccentsAndArticles() {
        assertEquals(MediaNameCore.normalize("The Amélie & Co."), MediaNameCore.normalize("amelie and co"))
    }
}
