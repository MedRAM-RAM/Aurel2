package com.aurel.home

import org.junit.Assert.*
import org.junit.Test

class BackupCoreTest {
    @Test fun keepsOnlyListedSettingsAndNoSecrets() {
        val prefs = mapOf<String, Any?>("language" to "ar", "autostart" to true, "stream_max_gb" to 4, "library_addon_key.enc" to "xx",
            "trakt_access" to "token", "library_addon_key" to "secret", "appearance" to 5)
        val text = BackupCore.export(prefs, listOf(BackupCore.Addon("https://v3-cinemeta.strem.io/manifest.json", true)), "1.6.0", 1L)
        assertFalse(text.contains("secret") || text.contains("token") || text.contains("xx"))
        val back = BackupCore.parse(text)
        assertEquals(mapOf("language" to "ar", "autostart" to true, "stream_max_gb" to 4), back.prefs)
        assertEquals(1, back.addons.size)
    }

    @Test fun refusesOtherFilesAndWrongTypes() {
        assertThrows(IllegalArgumentException::class.java) { BackupCore.parse("{") }
        assertThrows(IllegalArgumentException::class.java) { BackupCore.parse("""{"app":"other","format":1}""") }
        assertThrows(IllegalArgumentException::class.java) { BackupCore.parse("""{"app":"aurel","format":9}""") }
        val r = BackupCore.parse("""{"app":"aurel","format":1,"prefs":{"autostart":"yes","language":"en","evil":true,"trakt_access":"t"},
            "addons":[{"url":"javascript:x"},{"url":"https://a.b/manifest.json","enabled":false}]}""")
        assertEquals(mapOf("language" to "en"), r.prefs)
        assertEquals(listOf(false), r.addons.map { it.enabled })
    }
}
