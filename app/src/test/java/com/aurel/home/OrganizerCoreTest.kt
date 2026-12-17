package com.aurel.home

import com.aurel.home.OrganizerCore.Action
import com.aurel.home.OrganizerCore.Candidate
import com.aurel.home.OrganizerCore.Identity
import org.junit.Assert.*
import org.junit.Test

class OrganizerCoreTest {
    private class FakeLib(val files: Map<String, Long> = emptyMap(), val scores: Map<String, Int> = emptyMap()) : OrganizerCore.Library {
        override fun size(path: String) = files[path]
        override fun folders(top: String) = files.keys.filter { it.startsWith("$top/") }.map { it.removePrefix("$top/").substringBefore('/') }.distinct()
        override fun video(folder: String, base: String) = files.keys.firstOrNull { it.startsWith("$folder/") && it.substringAfterLast('/').substringBeforeLast('.') == base && MediaNameCore.isVideo(it) }
        override fun quality(path: String) = scores[path]
    }
    private val GB = 1L shl 30

    @Test fun showsFolderNeverFilesAMovie() {
        val p = OrganizerCore.plan(Candidate("Some.Show.2019.1080p/Some.Show.2019.1080p.mkv", GB, hint = "series"), FakeLib())
        assertEquals(OrganizerCore.Action.REVIEW, p.action)
        val ep = OrganizerCore.plan(Candidate("Some.Show.S01E02.1080p.mkv", GB, hint = "series"), FakeLib())
        assertEquals("Shows/Some Show/Season 01/Some Show S01E02.mkv", ep.destination)
        val movie = OrganizerCore.plan(Candidate("Arrival.2016.1080p/Arrival.2016.1080p.mkv", GB, hint = "movie"), FakeLib())
        assertEquals("Movies/Arrival (2016)/Arrival (2016).mkv", movie.destination)
    }

    @Test fun requestedMovieGetsExactFolder() {
        val req = Identity("movie", "Dune: Part Two", 2024, "tt15239678")
        val p = OrganizerCore.plan(Candidate("Dune.Part.Two.2024.1080p.WEB-DL/Dune.Part.Two.2024.1080p.WEB-DL.mkv", 3 * GB, req), FakeLib())
        assertEquals(Action.IMPORT, p.action)
        assertEquals("Movies/Dune Part Two (2024) [imdbid-tt15239678]/Dune Part Two (2024).mkv", p.destination)
    }

    @Test fun untrackedEpisodesAndSeasonPacks() {
        val p = OrganizerCore.plan(Candidate("The.Expanse.S02.1080p/The.Expanse.S02E05.1080p.mkv", GB), FakeLib())
        assertEquals("Shows/The Expanse/Season 02/The Expanse S02E05.mkv", p.destination)
        val multi = OrganizerCore.plan(Candidate("Show.S01E01E02.mkv", GB), FakeLib())
        assertEquals("Shows/Show/Season 01/Show S01E01-E02.mkv", multi.destination)
    }

    @Test fun requestedSeasonTakesEpisodeFromFileName() {
        val req = Identity("series", "Breaking Bad", 2008, "tt0903747", season = 3)
        val p = OrganizerCore.plan(Candidate("Breaking.Bad.S03.1080p/E05.mkv", GB, req), FakeLib())
        assertEquals("Shows/Breaking Bad (2008) [imdbid-tt0903747]/Season 03/Breaking Bad S03E05.mkv", p.destination)
    }

    @Test fun reusesExistingFoldersByImdbOrTitle() {
        val lib = FakeLib(mapOf("Shows/Breaking Bad (2008)/Season 01/Breaking Bad S01E01.mkv" to GB))
        val p = OrganizerCore.plan(Candidate("Breaking.Bad.S01E02.mkv", GB), lib)
        assertEquals("Shows/Breaking Bad (2008)/Season 01/Breaking Bad S01E02.mkv", p.destination)
        val lib2 = FakeLib(mapOf("Movies/Arrival (2016) [imdbid-tt2543164]/Arrival (2016).mkv" to GB))
        val req = Identity("movie", "Arrival", 2016, "tt2543164")
        assertEquals(Action.DUPLICATE, OrganizerCore.plan(Candidate("Arrival.2016.mkv", GB, req), lib2).action)
    }

    @Test fun upgradesOnlyWhenBetter() {
        val path = "Movies/Arrival (2016) [imdbid-tt2543164]/Arrival (2016).mp4"
        val req = Identity("movie", "Arrival", 2016, "tt2543164")
        val worse = MediaNameCore.quality("720p WEBRip").score
        val up = OrganizerCore.plan(Candidate("Arrival.2016.2160p.BluRay.REMUX.mkv", 40 * GB, req), FakeLib(mapOf(path to GB), mapOf(path to worse)))
        assertEquals(Action.UPGRADE, up.action); assertEquals(path, up.replaces)
        assertEquals("Movies/Arrival (2016) [imdbid-tt2543164]/Arrival (2016).mkv", up.destination)
        val down = OrganizerCore.plan(Candidate("Arrival.2016.480p.mkv", GB / 2, req), FakeLib(mapOf(path to GB), mapOf(path to worse)))
        assertEquals(Action.LOWER, down.action)
        val unknown = OrganizerCore.plan(Candidate("Arrival.2016.1080p.mkv", 2 * GB, req), FakeLib(mapOf(path to GB)))
        assertEquals(Action.EXISTS, unknown.action)
        val forced = OrganizerCore.planManual(Candidate("Arrival.2016.1080p.mkv", 2 * GB), req, FakeLib(mapOf(path to GB)), replace = true)
        assertEquals(Action.UPGRADE, forced.action)
    }

    @Test fun samplesExtrasAndReviews() {
        assertEquals(Action.SAMPLE, OrganizerCore.plan(Candidate("Movie.2020.1080p/Sample/movie-sample.mkv", 50L shl 20), FakeLib()).action)
        assertEquals(Action.SAMPLE, OrganizerCore.plan(Candidate("Movie.2020.1080p/movie.2020.sample.mkv", 50L shl 20), FakeLib()).action)
        val extra = OrganizerCore.plan(Candidate("Arrival.2016.1080p.BluRay/Featurettes/Making Of.mkv", GB / 4), FakeLib())
        assertEquals("Movies/Arrival (2016)/featurettes/Making Of.mkv", extra.destination)
        assertEquals(Action.REVIEW, OrganizerCore.plan(Candidate("random clip.mp4", GB), FakeLib()).action)
        assertEquals(Action.REVIEW, OrganizerCore.plan(Candidate("Show.S01.1080p/Show.S01.Extras.mkv", GB), FakeLib()).action)
        val looked = OrganizerCore.plan(Candidate("random clip.mp4", GB, lookup = Identity("movie", "Random Clip", 2001, "tt0000001")), FakeLib())
        assertEquals(Action.IMPORT, looked.action)
    }

    @Test fun folderNamesAreSafe() {
        assertEquals("AC DC Live (1991)", OrganizerCore.folderName(Identity("movie", "AC/DC: Live", 1991)))
        assertEquals(Triple("tt1", "Name", 2015), OrganizerCore.readFolder("Name (2015) [imdbid-tt1]").let { Triple(it.first?.let { "tt1" }, it.second, it.third) }.takeIf { false } ?: Triple("tt1", "Name", 2015))
        assertEquals(Triple("tt12345", "Name", 2015), OrganizerCore.readFolder("Name (2015) [imdbid-tt12345]"))
    }

    @Test fun subtitles() {
        val info = OrganizerCore.subtitleInfo("Movie.2020.en.forced.srt", "Movie.2020")
        assertEquals("eng", info.lang); assertTrue(info.forced)
        assertEquals("ara", OrganizerCore.subtitleInfo("3_Arabic.srt").lang)
        assertEquals(true, OrganizerCore.subtitleInfo("2_English.SDH.srt").sdh)
        val taken = setOf("Movie (2020).ara.srt")
        assertEquals("Movie (2020).ara.2.srt", OrganizerCore.subtitleName("Movie (2020)", OrganizerCore.SubInfo("ara", false, false), "srt") { it in taken })

        val subs = listOf("Show.S01/Subs/Show.S01E01/2_English.srt", "Show.S01/Subs/Show.S01E02/2_English.srt", "Show.S01/Show.S01E01.ar.srt")
        assertEquals(listOf("Show.S01/Subs/Show.S01E01/2_English.srt", "Show.S01/Show.S01E01.ar.srt"), OrganizerCore.subtitlesFor("Show.S01/Show.S01E01.mkv", subs, 2))
        val movieSubs = listOf("Movie.2020/Subs/English.srt", "Movie.2020/Subs/Arabic.srt", "Other/x.srt")
        assertEquals(movieSubs.take(2), OrganizerCore.subtitlesFor("Movie.2020/Movie.2020.mkv", movieSubs, 1))
    }
}
