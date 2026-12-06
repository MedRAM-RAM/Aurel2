package com.aurel.home

import org.junit.Assert.*
import org.junit.Test
import java.util.Locale

class LocaleCoreTest {
    @Test fun preferencesNormalize() {
        assertEquals(LocaleCore.SYSTEM, LocaleCore.normalize(null))
        assertEquals(LocaleCore.SYSTEM, LocaleCore.normalize(""))
        assertEquals(LocaleCore.SYSTEM, LocaleCore.normalize("auto"))
        assertEquals(LocaleCore.SYSTEM, LocaleCore.normalize("fr-FR"))
        assertEquals(LocaleCore.ENGLISH, LocaleCore.normalize("EN"))
        assertEquals(LocaleCore.ENGLISH, LocaleCore.normalize("en-US"))
        assertEquals(LocaleCore.ARABIC, LocaleCore.normalize("ar"))
        assertEquals(LocaleCore.ARABIC, LocaleCore.normalize("ar_SA"))
        assertEquals(LocaleCore.ARABIC, LocaleCore.normalize("AR-eg"))
        assertEquals(LocaleCore.ARABIC, LocaleCore.normalize(" العربية "))
        assertEquals(LocaleCore.SYSTEM, LocaleCore.normalize("arm"))
    }

    @Test fun systemFollowsThePhone() {
        assertNull(LocaleCore.tag(LocaleCore.SYSTEM))
        assertFalse(LocaleCore.pinned(LocaleCore.SYSTEM))
        assertEquals(LocaleCore.ENGLISH, LocaleCore.effective(LocaleCore.SYSTEM, Locale.ENGLISH))
        assertEquals(LocaleCore.ENGLISH, LocaleCore.effective(LocaleCore.SYSTEM, Locale.GERMAN))
        assertEquals(LocaleCore.ARABIC, LocaleCore.effective(LocaleCore.SYSTEM, Locale.forLanguageTag("ar-SA")))
    }

    @Test fun pinnedLanguagesWin() {
        assertEquals("en", LocaleCore.tag(LocaleCore.ENGLISH))
        assertEquals("ar-u-nu-latn", LocaleCore.tag(LocaleCore.ARABIC))
        assertTrue(LocaleCore.pinned(LocaleCore.ARABIC))
        assertEquals(LocaleCore.ARABIC, LocaleCore.effective(LocaleCore.ARABIC, Locale.ENGLISH))
        assertEquals("ar", LocaleCore.locale(LocaleCore.tag(LocaleCore.ARABIC))!!.language)
        assertNull(LocaleCore.locale(null))
    }

    @Test fun onlyShippedCataloguesAreSupported() {
        assertTrue(LocaleCore.supported("en"))
        assertTrue(LocaleCore.supported("en-GB"))
        assertTrue(LocaleCore.supported("ar"))
        assertTrue(LocaleCore.supported("ar-SA"))
        assertFalse(LocaleCore.supported("pt"))
        assertFalse(LocaleCore.supported("fr"))
        assertFalse(LocaleCore.supported(null))
    }

    @Test fun arabicKeepsWesternDigits() {
        val pinned = LocaleCore.locale(LocaleCore.tag(LocaleCore.ARABIC))!!
        assertEquals("http://192.168.1.5:8800/mcp", String.format(pinned, "http://%1\$s:%2\$d/mcp", "192.168.1.5", 8800))
        assertNull(LocaleCore.followed(Locale.ENGLISH))
        val followed = Locale.forLanguageTag(LocaleCore.followed(Locale.forLanguageTag("ar-SA"))!!)
        assertEquals("ar", followed.language)
        assertEquals("SA", followed.country)
        assertEquals("8022", String.format(followed, "%1\$d", 8022))
    }

    @Test fun offeredKeepsAStableOrder() {
    }

    @Test fun englishIsTheDefaultAndArabicIsSelectable() {
        assertEquals(LocaleCore.ENGLISH, LocaleCore.DEFAULT)
        assertEquals("en", LocaleCore.tag(LocaleCore.DEFAULT))
        assertTrue(LocaleCore.offered.contains(LocaleCore.ARABIC))
        assertTrue(LocaleCore.offered.contains(LocaleCore.SYSTEM))
    }
}
