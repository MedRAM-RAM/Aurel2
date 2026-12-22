package com.aurel.home

import java.io.File
import java.io.IOException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LibraryFilesTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun failedUpgradeRestoresThePreviousMovie() {
        val old = temp.newFile("movie.mkv").apply { writeText("previous") }
        val trash = File(temp.root, ".aurel-trash/1/movie.mkv")
        assertThrows(IOException::class.java) {
            LibraryFiles.replace(old, trash) { throw IOException("disk full") }
        }
        assertEquals("previous", old.readText())
        assertFalse(trash.exists())
    }

    @Test fun interruptedCopyLeavesExistingFilesAlone() {
        val source = temp.newFile("download").apply { writeText("new") }
        val dest = temp.newFile("movie").apply { writeText("original") }
        assertThrows(IOException::class.java) { LibraryFiles.copy(source, dest) }
        assertEquals("original", dest.readText())
        assertEquals("new", source.readText())
        assertEquals(2, temp.root.list()!!.size)
    }

    @Test fun undoRestoresTheOnlyRemainingCopy() {
        val source = temp.newFile("download").apply { writeText("episode") }
        val dest = File(temp.root, "library")
        LibraryFiles.copy(source, dest)
        assertTrue(source.delete())
        LibraryFiles.undoTransfer(source, dest, moved = false)
        assertEquals("episode", source.readText())
        assertFalse(dest.exists())
    }

    @Test fun undoNeverOverwritesANewDownload() {
        val source = temp.newFile("download").apply { writeText("new") }
        val dest = temp.newFile("library").apply { writeText("old") }
        assertThrows(IOException::class.java) { LibraryFiles.undoTransfer(source, dest, moved = true) }
        dest.setLastModified(source.lastModified())
        assertThrows(IOException::class.java) { LibraryFiles.undoTransfer(source, dest, moved = false) }
        assertEquals("new", source.readText())
        assertEquals("old", dest.readText())
    }

    @Test fun cleanupStopsAtRootsAndNeverDeletesOtherFiles() {
        val root = temp.newFolder("Downloads")
        val dir = File(root, "pack/disk1").apply { mkdirs() }
        val notes = File(root, "pack/readme.txt").apply { writeText("keep") }
        val movie = File(dir, "movie.mkv")
        LibraryFiles.pruneParents(movie, setOf(root))
        assertFalse(dir.exists())
        assertTrue(notes.exists())
        assertTrue(notes.delete())
        LibraryFiles.pruneParents(notes, setOf(root))
        assertTrue(root.exists())
        assertFalse(notes.parentFile!!.exists())
    }
}
