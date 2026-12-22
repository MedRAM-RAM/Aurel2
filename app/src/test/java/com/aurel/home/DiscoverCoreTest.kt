package com.aurel.home

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DiscoverCoreTest {
    private fun m(id: String, name: String, year: Int?) = StremioCore.MetaPreview(id, "movie", name, year, null, null)
    private val list = listOf(m("1", "Beta", 2012), m("2", "alpha", 2023), m("3", "Gamma", null), m("4", "Delta", 1994))

    @Test fun localSavedSearchIgnoresMarksAndCanIncludeYear() {
        val saved = list + m("5", "المُسَـافِر", 2024)
        assertEquals("5", DiscoverCore.searchSaved(saved, "المسافر 2024").single().id)
        assertEquals("2", DiscoverCore.searchSaved(saved, "ALPHA").single().id)
        assertTrue(DiscoverCore.searchSaved(saved, "المسافر 2012").isEmpty())
        assertEquals(saved, DiscoverCore.searchSaved(saved, " "))
    }

    @Test fun duplicateCatalogPagesStopAndKeepTheFirstOccurrence() {
        val loaded = mutableListOf(list.first())
        assertTrue(DiscoverCore.appendPage(loaded, list + list))
        assertEquals(list, loaded)
        assertFalse(DiscoverCore.appendPage(loaded, list))
        assertFalse(DiscoverCore.appendPage(loaded, emptyList()))
    }

    @Test fun sortsByYearAndName() {
        assertEquals(listOf("2", "1", "4", "3"), DiscoverCore.apply(list, DiscoverCore.Sort.NEWEST, DiscoverCore.Era.ANY).map { it.id })
        assertEquals(listOf("4", "1", "2", "3"), DiscoverCore.apply(list, DiscoverCore.Sort.OLDEST, DiscoverCore.Era.ANY).map { it.id })
        assertEquals(listOf("alpha", "Beta", "Delta", "Gamma"), DiscoverCore.apply(list, DiscoverCore.Sort.NAME, DiscoverCore.Era.ANY).map { it.name })
        assertEquals(list, DiscoverCore.apply(list, DiscoverCore.Sort.DEFAULT, DiscoverCore.Era.ANY))
    }

    @Test fun filtersByEra() {
        assertEquals(listOf("2"), DiscoverCore.apply(list, DiscoverCore.Sort.DEFAULT, DiscoverCore.Era.NEW).map { it.id })
        assertEquals(listOf("1"), DiscoverCore.apply(list, DiscoverCore.Sort.DEFAULT, DiscoverCore.Era.TENS).map { it.id })
        assertEquals(listOf("4"), DiscoverCore.apply(list, DiscoverCore.Sort.DEFAULT, DiscoverCore.Era.OLDER).map { it.id })
    }

    @Test fun historyKeepsFiveNewestWithoutDuplicates() {
        var h = emptyList<String>()
        for (q in listOf("a", "b", "c", "d", "e", "f")) h = DiscoverCore.remember(h, q)
        assertEquals(listOf("f", "e", "d", "c", "b"), h)
        assertEquals(listOf("C", "f", "e", "d", "b"), DiscoverCore.remember(h, " C "))
        assertEquals(h, DiscoverCore.remember(h, "  "))
        assertEquals(h, DiscoverCore.historyFromJson(DiscoverCore.historyToJson(h)))
        assertTrue(DiscoverCore.historyFromJson("not json").isEmpty())
    }

    @Test fun watchLaterToggleAndRoundTrip() {
        var saved = DiscoverCore.toggle(emptyList(), list[0])
        saved = DiscoverCore.toggle(saved, list[2])
        assertEquals(listOf("3", "1"), saved.map { it.id })
        val back = DiscoverCore.watchLaterFromJson(DiscoverCore.watchLaterToJson(saved))
        assertEquals(listOf("3", "1"), back.map { it.id })
        assertNull(back[0].year); assertEquals(2012, back[1].year)
        assertEquals(listOf("3"), DiscoverCore.toggle(saved, list[0]).map { it.id })
        assertTrue(DiscoverCore.watchLaterFromJson("{").isEmpty())
    }

    @Test fun findsATrailer() {
        assertEquals("https://www.youtube.com/watch?v=abcDEF12345", DiscoverCore.trailerUrl(JSONObject("""{"trailers":[{"source":"abcDEF12345","type":"Trailer"}]}""")))
        assertEquals("https://www.youtube.com/watch?v=xyz987_-AB", DiscoverCore.trailerUrl(JSONObject("""{"trailerStreams":[{"ytId":"xyz987_-AB"}],"trailers":[{"source":"abcDEF12345"}]}""")))
        assertNull(DiscoverCore.trailerUrl(JSONObject("""{"trailers":[{"source":"a b; rm"}]}""")))
        assertNull(DiscoverCore.trailerUrl(JSONObject()))
    }
}
