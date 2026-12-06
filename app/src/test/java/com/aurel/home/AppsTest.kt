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
        assertEquals("apk", byId.getValue("jellyfin").update.kind)
        assertEquals(listOf("jellyfin", "jellyfin-web", "jellyfin-ffmpeg", "fontconfig", "font-dejavu", "harfbuzz"), byId.getValue("jellyfin").update.packages)
        assertTrue(byId.getValue("jellyfin").openable)
        assertEquals("apk", byId.getValue("qbittorrent").update.kind)
        assertEquals("apk", byId.getValue("aria2").update.kind)

        // Jellyfin's install script sets up the Movies and Shows libraries the organizer fills.
        assertTrue(byId.getValue("jellyfin").install.contains("for lib in Movies:movies Shows:tvshows"))
        assertFalse(catalog.any { "media-stack" in it.install })
    }

    @Test fun omitsUpdateFallsBackToOciOrManual() {
        val json = """
            [
              {
                "id": "custom-oci", "name": "OCI App", "description": "d", "port": 8000,
                "install": "true", "run": [], "images": {"server": "ghcr.io/example/app:v1.0.0"}
              },
              {
                "id": "custom-plain", "name": "Plain App", "description": "d", "port": 8001,
                "install": "true", "run": ["/usr/bin/plain"]
              }
            ]
        """.trimIndent()
        val apps = Apps.parse(json)
        assertEquals("oci", apps[0].update.kind)
        assertEquals("manual", apps[1].update.kind)
    }
}
