package com.aurel.home

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class TraktCoreTest {
    @Test fun buildsTheSignInAddress() {
        // The RFC 7636 example verifier and challenge.
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", TraktCore.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
        val url = TraktCore.authorizeUrl("id1", TraktCore.REDIRECT, "st", "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk")
        assertTrue(url.contains("client_id=id1") && url.contains("redirect_uri=aurel%3A%2F%2Ftrakt") && url.contains("code_challenge_method=S256"))
        assertEquals("abc", TraktCore.codeFrom("aurel://trakt?code=abc&state=x"))
        assertEquals("abc", TraktCore.codeFrom(" abc "))
    }

    @Test fun readsShelvesAndLists() {
        val arr = JSONArray("""[
          {"watchers":9,"movie":{"title":"Dune","year":2021,"ids":{"imdb":"tt1160419"}}},
          {"show":{"title":"Severance","year":2022,"ids":{"imdb":"tt11280740"}}},
          {"movie":{"title":"No id","year":2000,"ids":{}}},
          {"movie":{"title":"Dune","year":2021,"ids":{"imdb":"tt1160419"}}}]""")
        val t = TraktCore.titles(arr, "movie")
        assertEquals(listOf("tt1160419", "tt11280740"), t.map { it.id })
        assertEquals(listOf("movie", "series"), t.map { it.type })
        assertEquals(2021, t[0].year)
        val bare = TraktCore.titles(JSONArray("""[{"title":"Heat","year":1995,"ids":{"imdb":"tt0113277"}}]"""), "movie")
        assertEquals("movie", bare[0].type)
        assertTrue(TraktCore.titles(null, "movie").isEmpty())
    }

    @Test fun shelfPaths() {
        assertEquals("/movies/trending?limit=20&page=1", TraktCore.shelfPath("trending", "movie", 0))
        assertEquals("/shows/anticipated?limit=20&page=3", TraktCore.shelfPath("anticipated", "series", 40))
        assertEquals("/recommendations/movies?limit=20", TraktCore.shelfPath("recommended", "movie", 20))
        assertNull(TraktCore.shelfPath("nope", "movie", 0))
        assertNull(TraktCore.shelfPath("trending", "both", 0))
    }

    @Test fun downloadListGivesUpAfterTwelveTries() {
        fun m(id: String) = StremioCore.MetaPreview(id, "movie", id, null, null, null)
        val due = TraktCore.due(listOf(m("tt1"), m("tt2"), m("tt3")), setOf("tt1"), mapOf("tt2" to 12, "tt3" to 11))
        assertEquals(listOf("tt3"), due.map { it.id })
        assertEquals(mapOf("tt1" to 2), TraktCore.mapFromJson("""{"tt1":2}"""))
        assertEquals(setOf("a"), TraktCore.setFromJson("""["a"]"""))
        assertTrue(TraktCore.setFromJson("{").isEmpty())
    }

    @Test fun readsWhatOtherPlayersShow() {
        val ep = TraktCore.parsePlaying("Severance S02E05 - Trojan's Horse")!!
        assertEquals("Severance", ep.name); assertEquals(2, ep.season); assertEquals(5, ep.episode)
        val x = TraktCore.parsePlaying("The Wire - 3x07")!!
        assertEquals("The Wire", x.name); assertEquals(3, x.season)
        val movie = TraktCore.parsePlaying("Heat (1995)")!!
        assertEquals("Heat", movie.name); assertEquals(1995, movie.year); assertFalse(movie.isEpisode)
        assertNull(TraktCore.parsePlaying("  "))
        assertEquals("Dune.Part.Two".let { TraktCore.parsePlaying(it)!!.name }, "Dune Part Two")
    }

    @Test fun matchesTheRightTitle() {
        val res = JSONArray("""[{"movie":{"title":"Heat","year":2013,"ids":{"imdb":"tt1"}}},{"movie":{"title":"Heat","year":1995,"ids":{"imdb":"tt0113277"}}}]""")
        assertEquals("tt0113277", TraktCore.match(res, TraktCore.parsePlaying("Heat (1995)")!!)!!.optString("imdb"))
        assertNull(TraktCore.match(res, TraktCore.parsePlaying("Other (1995)")!!))
        val body = TraktCore.scrobbleBody(JSONObject().put("imdb", "tt1"), TraktCore.parsePlaying("Show S01E02")!!, 120.0)
        assertEquals(100.0, body.getDouble("progress"), 0.0)
        assertEquals(2, body.getJSONObject("episode").getInt("number"))
    }

    @Test fun scrobbleStepsFollowThePlayer() {
        fun p(k: String, paused: Boolean = false, pct: Double = 10.0) = TraktCore.Play(k, paused, pct)
        assertTrue(TraktCore.steps(null, null).isEmpty())
        assertEquals(listOf(TraktCore.Act.START), TraktCore.steps(null, p("a")).map { it.act })
        assertTrue(TraktCore.steps(null, p("a", true)).isEmpty())
        assertEquals(listOf(TraktCore.Act.PAUSE), TraktCore.steps(p("a"), p("a", true)).map { it.act })
        assertEquals(listOf(TraktCore.Act.START), TraktCore.steps(p("a", true), p("a")).map { it.act })
        assertEquals(listOf(TraktCore.Act.STOP), TraktCore.steps(p("a", pct = 91.0), null).map { it.act })
        assertEquals(listOf(TraktCore.Act.STOP, TraktCore.Act.START), TraktCore.steps(p("a"), p("b")).map { it.act })
        assertTrue(TraktCore.steps(p("a"), p("a", pct = 50.0)).isEmpty())
        assertEquals(50.0, TraktCore.percent(30, 60) + 0.0, 0.0)
    }
}
