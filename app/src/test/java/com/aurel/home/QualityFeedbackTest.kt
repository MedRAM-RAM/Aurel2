package com.aurel.home

import org.junit.Assert.*
import org.junit.Test

class QualityFeedbackTest {
    private val gb = 1L shl 30

    @Test fun suggestsFromScreenAndSpace() {
        QualityCore.suggest(1080, 100 * gb).let { assertEquals(1080, it.resolution); assertEquals(8, it.maxGb) }
        QualityCore.suggest(720, 8 * gb).let { assertEquals(720, it.resolution); assertEquals(2, it.maxGb) }
        QualityCore.suggest(1440, 500 * gb).let { assertEquals(1080, it.resolution); assertEquals(0, it.maxGb) }
        assertEquals(2160, QualityCore.suggest(2160, 50 * gb).resolution)
        assertEquals(480, QualityCore.suggest(480, 50 * gb).resolution)
        assertTrue(QualityCore.suggest(1080, 30 * gb).maxGb == 4)
    }

    @Test fun feedbackLinkCarriesDeviceDetails() {
        val url = FeedbackCore.issueUrl(false, FeedbackCore.Device("1.7.0", "Android 14", "Pixel 8", "ar", "arm64-v8a"))
        assertTrue(url.startsWith(FeedbackCore.ISSUES + "?title=Problem%3A%20&body="))
        assertTrue(url.contains("Pixel%208") && url.contains("1.7.0") && !url.contains(" "))
        assertTrue(FeedbackCore.issueUrl(true, FeedbackCore.Device("1", "a", "b", "en", "x")).contains("Suggestion"))
    }
}
