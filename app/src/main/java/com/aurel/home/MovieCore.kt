package com.aurel.home

import com.aurel.home.SeriesCore.DAY
import com.aurel.home.SeriesCore.HOUR
import com.aurel.home.SeriesCore.Status
import java.time.LocalDate

/**
 * The rules of a monitored movie, in the way Radarr works: when it is worth looking for, how often, and
 * when a better release is still wanted. Which releases qualify is decided by [SeriesCore.acceptable], as
 * for episodes. Pure Kotlin, unit tested; [MovieTracker] keeps the state in movies.json.
 */
object MovieCore {
    /** How often a movie's release date is read again: daily until it is out, weekly afterwards. */
    fun checkDelay(released: Boolean) = if (released) 7 * DAY else DAY

    /**
     * Whether a movie is out. The addons' date is the first release; one without a date counts as out
     * from the year after its own (and in its own year, when it is this one, it is not known yet).
     */
    fun released(releasedAt: Long?, year: Int?, now: Long): Boolean {
        if (releasedAt != null) return releasedAt + SeriesCore.GRACE_MS <= now
        val current = LocalDate.ofEpochDay(now / DAY).year
        return year != null && year < current
    }

    fun status(monitored: Boolean, have: Boolean, active: Boolean, upgradable: Boolean, released: Boolean): Status = when {
        active -> Status.DOWNLOADING
        have -> if (upgradable) Status.UPGRADABLE else Status.HAVE
        !monitored -> Status.UNMONITORED
        !released -> Status.UNAIRED
        else -> Status.WANTED
    }

    /**
     * When to look again. A movie just asked for is searched often for a few hours. One still in cinemas has
     * only camera recordings, which are never taken: its good release comes within months, so it is
     * looked for every three hours until then, and twice a day once it is old and still nowhere to be found.
     */
    fun searchDelay(now: Long, releasedAt: Long?, wantedSince: Long): Long {
        val waiting = now - wantedSince
        return when {
            waiting < 6 * HOUR -> SeriesCore.SEARCH_MS
            waiting < 2 * DAY -> HOUR
            releasedAt != null && now - releasedAt < 180 * DAY -> 3 * HOUR
            waiting < 30 * DAY -> 6 * HOUR
            else -> 12 * HOUR
        }
    }

    /** A movie below the cutoff is looked for again this often, more and more rarely after it was filed. */
    fun upgradeDelay(now: Long, haveSince: Long): Long = if (now - haveSince < 30 * DAY) 12 * HOUR else 7 * DAY
}
