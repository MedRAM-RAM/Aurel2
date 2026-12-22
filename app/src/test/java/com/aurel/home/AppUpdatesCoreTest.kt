package com.aurel.home

import org.junit.Assert.*
import org.junit.Test

class AppUpdatesCoreTest {
    @Test fun apkParsingHandlesHyphenatedPackagesAndVersions() {
        val db = """
            C:Q1abc=
            P:jellyfin
            V:10.10.6-r0

            P:jellyfin-web
            V:10.10.6-r0

            P:qbittorrent-nox
            V:5.0.4-r1

            P:adguardhome
            V:0.107.56-r0
        """.trimIndent()
        val installed = AppUpdatesCore.parseApkInstalled(db)
        assertEquals("5.0.4-r1", installed["qbittorrent-nox"])

        val apkVersionOut = """
            Installed:                                Available:
            jellyfin-web-10.10.6-r0                   < 10.10.7-r0
            qbittorrent-nox-5.0.4-r1                  < 5.1.0-r0
        """.trimIndent()
        val upgradable = AppUpdatesCore.parseApkUpgradable(apkVersionOut, installed)
        assertEquals("10.10.7-r0", upgradable["jellyfin-web"])
        assertEquals("5.1.0-r0", upgradable["qbittorrent-nox"])

        val jf = AppUpdatesCore.checkApk(listOf("jellyfin", "jellyfin-web"), installed, upgradable, 77)
        assertEquals(AppUpdatesCore.STATUS_OUTDATED, jf.status)
        assertEquals("10.10.6-r0", jf.installedVersion)
        assertEquals("10.10.7-r0", jf.availableVersion)

        val ag = AppUpdatesCore.checkApk(listOf("adguardhome"), installed, upgradable, 77)
        assertEquals(AppUpdatesCore.STATUS_CURRENT, ag.status)
        assertEquals("0.107.56-r0", ag.installedVersion)

        val missingDependency = AppUpdatesCore.checkApk(listOf("jellyfin", "font-dejavu"), installed, emptyMap(), 77)
        assertEquals(AppUpdatesCore.STATUS_UNKNOWN, missingDependency.status)
        assertEquals(installed["jellyfin"], missingDependency.installedVersion)
    }

    @Test fun batchSummary() {
        assertNull(AppUpdatesCore.formatBatchSummary(2, listOf("Jellyfin", "Seerr"), emptyList()))
        assertEquals(
            "Updated 1 of 2 apps; failed: Home Assistant (timeout)",
            AppUpdatesCore.formatBatchSummary(2, listOf("Jellyfin"), listOf("Home Assistant" to "timeout")),
        )
    }
}
