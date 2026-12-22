package com.aurel.home

import com.aurel.home.OrganizerCore.Identity
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class LibraryTest {
    @get:Rule val tmp = TemporaryFolder()
    private val library by lazy { Library { tmp.root.let { d -> MediaDirs(d, d, d, d, File(d, "Movies"), File(d, "Shows")) } } }
    private fun file(path: String, bytes: Int = 10) = File(tmp.root, path).apply { parentFile!!.mkdirs(); writeBytes(ByteArray(bytes)) }

    @Test fun deletesAnEpisodeWithItsSubtitlesOnly() {
        val dir = "Shows/The Expanse (2015) [imdbid-tt3230854]"
        val one = file("$dir/Season 01/The Expanse S01E01.mkv", 100); val sub = file("$dir/Season 01/The Expanse S01E01.ara.srt")
        val ten = file("$dir/Season 01/The Expanse S01E10.mkv"); val other = file("$dir/Season 02/The Expanse S02E01.mkv")
        val show = library.find("series", "tt3230854")!!
        assertEquals(100, library.delete(show, 1, 1))
        assertFalse(one.exists() || sub.exists()); assertTrue(ten.exists() && other.exists())
        assertEquals(setOf("1:10", "2:1"), library.find("series", "tt3230854")!!.videos.keys)
        library.delete(library.find("series", "tt3230854")!!, 1)
        assertFalse(ten.parentFile!!.exists()); assertTrue(other.exists())
        library.delete(library.find("series", "tt3230854")!!)
        assertNull(library.find("series", "tt3230854")); assertTrue(File(tmp.root, "Shows").isDirectory)
    }

    @Test fun renamesAWrongMatchAndRefusesToMerge() {
        file("Movies/Arival (2016)/Arival (2016).mkv"); file("Movies/Heat (1995) [imdbid-tt0113277]/Heat.mkv")
        val wrong = library.items().first { it.name == "Arival" }
        val dir = library.rename(wrong, Identity("movie", "Arrival", 2016, "tt2543164"))
        assertEquals("Arrival (2016) [imdbid-tt2543164]", dir.name)
        assertEquals("Arrival", library.find("movie", "tt2543164")!!.name)
        assertThrows(IOException::class.java) { library.rename(library.find("movie", "tt2543164")!!, Identity("movie", "Heat", 1995, "tt0113277")) }
    }
}
