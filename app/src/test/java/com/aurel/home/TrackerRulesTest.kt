package com.aurel.home

import com.aurel.home.HoldCore.Limits
import com.aurel.home.SeriesCore.DAY
import com.aurel.home.SeriesCore.HOUR
import com.aurel.home.SeriesCore.Status
import org.junit.Assert.*
import org.junit.Test

/** When downloads wait, when a movie is looked for, and which releases the user's settings allow. */
class TrackerRulesTest {
    private val now = SeriesCore.parseReleased("2025-06-10")!!

    @Test fun holdsOnlyWhatTheUserAskedFor() {
        assertNull(HoldCore.reason(Limits(), metered = true, percent = 3, charging = false, tempC = 60f, was = null))
        assertEquals("wifi", HoldCore.reason(Limits(wifiOnly = true), true, 90, true, 30f, null))
        val battery = Limits(minBattery = 20)
        assertEquals("battery", HoldCore.reason(battery, false, 19, false, 30f, null))
        assertNull("charging", HoldCore.reason(battery, false, 5, true, 30f, null))
        assertNull("unknown level", HoldCore.reason(battery, false, -1, false, 30f, null))
        assertEquals("stays until there is some margin", "battery", HoldCore.reason(battery, false, 23, false, 30f, "battery"))
        assertNull(HoldCore.reason(battery, false, 25, false, 30f, "battery"))
        val heat = Limits(hotC = 45)
        assertEquals("heat", HoldCore.reason(heat, false, 90, true, 45f, null)); assertEquals("heat", HoldCore.reason(heat, false, 90, true, 42f, "heat"))
        assertNull(HoldCore.reason(heat, false, 90, true, 42f, null))
    }

    @Test fun aMovieIsOutAfterItsDateOrItsYear() {
        assertTrue(MovieCore.released(now - DAY, 2025, now)); assertFalse(MovieCore.released(now + DAY, 2025, now))
        assertTrue(MovieCore.released(null, 2024, now)); assertFalse(MovieCore.released(null, 2025, now)); assertFalse(MovieCore.released(null, null, now))
    }

    @Test fun movieStatusAndHowOftenItIsLookedFor() {
        assertEquals(Status.WANTED, MovieCore.status(true, false, false, false, true)); assertEquals(Status.UNAIRED, MovieCore.status(true, false, false, false, false))
        assertEquals(Status.UPGRADABLE, MovieCore.status(true, true, false, true, true)); assertEquals(Status.HAVE, MovieCore.status(false, true, false, false, true))
        assertEquals(Status.DOWNLOADING, MovieCore.status(false, false, true, false, true)); assertEquals(Status.UNMONITORED, MovieCore.status(false, false, false, false, true))
        assertEquals(SeriesCore.SEARCH_MS, MovieCore.searchDelay(now, now, now - HOUR))
        assertEquals(3 * HOUR, MovieCore.searchDelay(now, now - 60 * DAY, now - 40 * DAY)); assertEquals(12 * HOUR, MovieCore.searchDelay(now, now - 900 * DAY, now - 40 * DAY))
    }

    private fun stream(release: String) = StremioCore.parseStreams(org.json.JSONObject("""{"streams":[{"infoHash":"${"a".repeat(40)}","title":"$release\n👤 50 💾 4 GB"}]}"""), "T").single()

    @Test fun releasePreferences() {
        val hevc = stream("Movie.2024.1080p.WEB-DL.x265-GRP"); val avc = stream("Movie.2024.1080p.WEB-DL.x264-OTHER")
        val taste = { b: String, p: String -> StremioCore.Taste(StremioCore.Taste.parse(b), StremioCore.Taste.parse(p)) }
        assertFalse(taste("3d, grp", "").allows(hevc)); assertTrue(taste("gr", "").allows(hevc)); assertTrue(taste("grp", "").allows(avc))
        assertFalse(StremioCore.Taste(codec = "avc").allows(hevc)); assertTrue(StremioCore.Taste(codec = "avc").allows(avc))
        assertTrue(StremioCore.Taste(codec = "hevc").bonus(hevc) > StremioCore.Taste(codec = "hevc").bonus(avc))
        assertTrue(taste("", "OTHER").bonus(avc) > 0)
        assertFalse(StremioCore.Taste(noHdr = true).allows(stream("Movie.2024.2160p.WEB-DL.HDR10.x265")))
        val original = StremioCore.Taste(originalOnly = true)
        assertFalse(original.allows(stream("Movie.2024.TRUEFRENCH.1080p.WEB-DL.x264"))); assertTrue(original.allows(stream("Movie.2024.MULTI.FRENCH.1080p.WEB-DL.x264")))
        assertFalse(StremioCore.Prefs(maxSizeGb = 3.0).fits(avc)); assertTrue(StremioCore.Prefs(maxSizeGb = 5.0).fits(avc))
        assertFalse(StremioCore.Prefs().fits(stream("Movie.2024.1080p.HDCAM.x264")))
    }

    @Test fun subtitleFormats() {
        assertEquals("srt", OrganizerCore.subtitleFormat("\uFEFF1\n00:00:01,000 --> 00:00:02,000\nHi".toByteArray()))
        assertEquals("vtt", OrganizerCore.subtitleFormat("WEBVTT\n\n00:01.000 --> 00:02.000".toByteArray()))
        assertEquals("ass", OrganizerCore.subtitleFormat("[Script Info]\nTitle: x".toByteArray()))
        assertNull(OrganizerCore.subtitleFormat("<html>Not found</html>".toByteArray()))
    }
}
