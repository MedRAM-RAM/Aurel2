package com.aurel.home

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LibraryIndexTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun file(path: String, bytes: Int = 10) = File(tmp.root, path).apply { parentFile!!.mkdirs(); writeBytes(ByteArray(bytes)) }

    @Test fun scansMoviesAndShowsAndAnswersLikeAStremioAddon() {
        file("Movies/Arrival (2016) [imdbid-tt2543164]/Arrival (2016).mkv", 100)
        file("Movies/Arrival (2016) [imdbid-tt2543164]/Arrival (2016).ara.srt")
        file("Movies/Arrival (2016) [imdbid-tt2543164]/featurettes/Making Of.mkv", 5)
        file("Movies/Home Video (2001)/Home Video (2001).mp4")
        file("Shows/The Expanse (2015) [imdbid-tt3230854]/Season 02/The Expanse S02E05.mkv")
        file("Shows/The Expanse (2015) [imdbid-tt3230854]/Season 02/The Expanse S02E06-E07.mkv")
        file("Movies/Empty (2000)/notes.txt")
        val items = LibraryIndex.scan(tmp.root)
        assertEquals(3, items.size)
        val show = items.first { it.type == "series" }
        assertEquals(setOf("2:5", "2:6", "2:7"), show.videos.keys)
        val local = items.first { it.name == "Home Video" }
        assertTrue(local.id.startsWith("aurel:m:"))

        val base = "http://10.0.0.2:7070/key"
        val manifest = LibraryIndex.answer(listOf("manifest.json"), items, base) as org.json.JSONObject
        assertEquals("com.aurel.home.library", manifest.getString("id"))
        StremioCore.parseManifest(manifest).let { assertTrue(it.supports("stream", "movie", "tt1")); assertTrue(it.supports("meta", "movie", "aurel:m:1")); assertFalse(it.supports("meta", "movie", "tt1")) }

        val catalog = LibraryIndex.answer(listOf("catalog", "movie", "aurel-movie", "search=arr.json"), items, base) as org.json.JSONObject
        assertEquals(listOf("tt2543164"), (0 until catalog.getJSONArray("metas").length()).map { catalog.getJSONArray("metas").getJSONObject(it).getString("id") })

        val streams = LibraryIndex.answer(listOf("stream", "series", "tt3230854:2:6.json"), items, base) as org.json.JSONObject
        val url = streams.getJSONArray("streams").getJSONObject(0).getString("url")
        assertEquals("$base/file/tt3230854%3A2%3A6/The%20Expanse%20S02E06-E07.mkv", url)
        assertEquals("The Expanse S02E06-E07.mkv", (LibraryIndex.answer(listOf("file", "tt3230854:2:6", "x"), items, base) as File).name)

        val subs = LibraryIndex.answer(listOf("subtitles", "movie", "tt2543164.json"), items, base) as org.json.JSONObject
        assertEquals("ara", subs.getJSONArray("subtitles").getJSONObject(0).getString("lang"))
        assertEquals("Arrival (2016).ara.srt", (LibraryIndex.answer(listOf("sub", "tt2543164", "0", "x"), items, base) as File).name)

        val meta = LibraryIndex.answer(listOf("meta", "series", "${show.id}.json"), items, base) as org.json.JSONObject
        assertEquals(3, meta.getJSONObject("meta").getJSONArray("videos").length())
        assertEquals(0, (LibraryIndex.answer(listOf("stream", "movie", "tt0000001.json"), items, base) as org.json.JSONObject).getJSONArray("streams").length())
        assertNull(LibraryIndex.answer(listOf("nothing"), items, base))
    }
}
