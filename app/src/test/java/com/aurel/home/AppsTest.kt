package com.aurel.home

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class AppsTest {
    @Test fun parsesRealCatalogWithValidUpdateSpecs() {
        val file = listOf(File("src/main/assets/apps.json"), File("app/src/main/assets/apps.json")).first(File::isFile)
        val catalog = Apps.parse(file.readText())
        assertEquals(listOf("jellyfin", "qbittorrent", "aria2"), catalog.map { it.id })

        val byId = catalog.associateBy { it.id }
        assertEquals(listOf("jellyfin", "jellyfin-web", "jellyfin-ffmpeg", "fontconfig", "font-dejavu", "harfbuzz"), byId.getValue("jellyfin").packages)
        assertTrue(byId.getValue("jellyfin").openable)

        // Jellyfin's install script sets up the Movies and Shows libraries the organizer fills.
        assertTrue(byId.getValue("jellyfin").install.contains("for lib in Movies:movies Shows:tvshows"))
        assertFalse(catalog.any { "media-stack" in it.install })
    }
}
