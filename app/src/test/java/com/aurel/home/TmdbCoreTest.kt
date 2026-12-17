package com.aurel.home

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class TmdbCoreTest {
    @Test fun urls() {
        assertEquals("https://api.themoviedb.org/3/search/tv?query=The+Expanse&first_air_date_year=2015&language=en-US&include_adult=false&api_key=abc",
            TmdbCore.searchUrl("abc", "The Expanse", 2015, "series"))
        assertFalse(TmdbCore.searchUrl("eyJhbGciOi.x.y", "Dune", null, "movie").contains("api_key"))
        assertEquals("https://api.themoviedb.org/3/movie/27205/external_ids?api_key=abc", TmdbCore.externalIdsUrl("abc", 27205, "movie"))
    }

    @Test fun matchesEnglishOrOriginalTitleOnly() {
        val o = JSONObject("""{"results":[
            {"id":1,"title":"Inception: The Cobol Job","original_title":"Inception: The Cobol Job","release_date":"2010-12-07"},
            {"id":27205,"title":"Inception","original_title":"Inception","release_date":"2010-07-15"},
            {"id":9,"title":"The Message","original_title":"الرسالة","release_date":"1976-03-09"}]}""")
        val hits = TmdbCore.parseSearch(o, "movie")
        assertEquals(27205, TmdbCore.best(hits, "Inception", 2010)?.tmdbId)
        assertEquals(27205, TmdbCore.best(hits, "Inception", null)?.tmdbId)
        assertNull(TmdbCore.best(hits, "Inception", 2015))
        assertEquals("The Message", TmdbCore.best(hits, "الرسالة", 1976)?.title)
        assertNull(TmdbCore.best(hits, "Interstellar", 2014))
        assertEquals("tt1375666", TmdbCore.imdbOf(JSONObject("""{"imdb_id":"tt1375666"}""")))
        assertNull(TmdbCore.imdbOf(JSONObject("""{"imdb_id":null}""")))
    }

    @Test fun trackerListParsing() {
        val list = TrackersCore.parse("udp://tracker.opentrackr.org:1337/announce\n\nhttp://a.b:80/announce\nnot a tracker\nftp://x/y\nudp://tracker.opentrackr.org:1337/announce\n")
        assertEquals(listOf("udp://tracker.opentrackr.org:1337/announce", "http://a.b:80/announce"), list)
    }
}
