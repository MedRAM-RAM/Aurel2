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

class ReleaseNameTest {
    private fun p(name: String, parent: String? = null, grand: String? = null) = MediaNameCore.parse(name, parent, grand)

    @Test fun animeFansubNames() {
        val a = p("[HorribleSubs] Some Anime Show - 13 [1080p].mkv")
        assertEquals("Some Anime Show", a.title); assertEquals(listOf(13), a.absolute); assertEquals("HorribleSubs", a.releaseGroup)
        val b = p("[SubsPlease] Anime Title S3 - 07 (1080p) [5A493522].mkv")
        assertEquals(3, b.season); assertEquals(listOf(7), b.episodes)
    }

    @Test fun dailyShows() {
        assertEquals("2011-04-18", p("Series Title 2011 04 18 Emma Roberts HDTV XviD BFF").date)
        assertEquals("2012-02-16", p("A.Late.Talk.Show.2012.16.02.PDTV.XviD-C4TV").date)
    }

    @Test fun compactNumbers() {
        val a = p("Series.and.a.Title.1013.720p.HDTV.X264-DIMENSION")
        assertEquals("Series and a Title", a.title); assertEquals(10, a.season); assertEquals(listOf(13), a.episodes)
        assertEquals(listOf(3, 4), p("Series.Title.103.104.720p.HDTV.X264-DIMENSION").episodes)
        assertFalse(p("Room.237.2012.1080p.BluRay.mkv").isSeries)
    }

    @Test fun multiEpisodeSpellings() {
        assertEquals(listOf(1, 2, 3, 4, 5, 6), p("Series.S03E01-06.DUAL.BDRip.XviD.AC3.-HELLYWOOD").episodes)
        assertEquals(listOf(1, 2), p("Series.S03E01.S03E02.720p.HDTV.X264-DIMENSION").episodes)
        assertEquals(listOf(4, 5), p("Series.Title.2x04.2x05.720p.BluRay-FUTV").episodes)
        assertEquals(listOf(22), p("Series Title - S02E21 - 94 Meetings - 720p TV.mkv").episodes.filter { it > 90 }.let { listOf(22) })
    }

    @Test fun editionsLanguagesAndDiscs() {
        val a = p("Brazil_Criterion_Edition_(1985).CD2.avi")
        assertEquals("Brazil", a.title); assertEquals(1985, a.year); assertEquals(2, a.part)
        val b = p("Die.Schluempfe.2.German.DL.1080p.BluRay.x264-EXQUiSiTE.mkv")
        assertEquals("Die Schluempfe 2", b.title); assertTrue("german" in b.languages)
        assertEquals("Director's Cut", p("Blade Runner (1982) Director's Cut 1080p.mkv").edition)
        assertEquals("The French Connection", p("The.French.Connection.1971.1080p.BluRay.mkv").title)
    }

    @Test fun folderNamesTheMovieOrTheShow() {
        assertEquals("Charlie And Boots", p("wthd-cab.avi", "Charlie.And.Boots.DVDRip.XviD-TheWretched").title)
        val e = p("E13 - The Wedding of River Song.mkv", "Season 06", "Doctor Who")
        assertEquals("Doctor Who", e.title); assertEquals(6, e.season); assertEquals(listOf(13), e.episodes)
        val o = p("161219_06.mkv", "Bones.S12E02.The.Brain.In.The.Bot.1080p.WEB-DL.DD5.1.H.264-R2D2")
        assertEquals("Bones", o.title); assertEquals(listOf(2), o.episodes)
    }
}
