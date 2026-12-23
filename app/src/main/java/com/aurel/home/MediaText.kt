package com.aurel.home

import android.content.Context
import android.content.Intent
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date
import java.util.TimeZone

/** What the engine's answers say in words, and the way to a title: the same on every screen. */

fun Context.openTitle(type: String, id: String, name: String, year: Int = 0, poster: String = "") =
    startActivity(Intent(this, TitleActivity::class.java).putExtra("type", type).putExtra("id", id).putExtra("name", name).putExtra("year", year).putExtra("poster", poster))

/** Opens the title an entry of an answer is about. */
fun Context.openTitle(o: JSONObject, id: String = o.optString("id")) = openTitle(o.optString("type"), id, o.optString("name"), o.optInt("year", 0), o.optString("poster"))

/** Air and release dates are days in UTC: shown as that day everywhere. */
fun Context.utcDay(ms: Long): String = DateFormat.getDateInstance(DateFormat.MEDIUM, resources.configuration.locales[0]).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms))

fun episodeCode(season: Int, episode: Int) = "S%02dE%02d".format(java.util.Locale.ROOT, season, episode)

/** "S01E02", "Season 1", "Whole show" or a movie's year. */
fun Context.partOf(o: JSONObject): String = when {
    o.optString("type") != "series" -> o.optInt("year", 0).takeIf { it > 0 }?.toString().orEmpty()
    o.optBoolean("pack") -> if (o.isNull("season")) getString(R.string.lib_whole_show) else getString(R.string.title_season, o.optInt("season"))
    o.isNull("season") || o.isNull("episode") -> ""
    else -> episodeCode(o.optInt("season"), o.optInt("episode"))
}

/** The state of a monitored movie or episode. */
fun Context.statusText(st: String, movie: Boolean = false) = getString(when (st) {
    "have" -> R.string.series_st_have; "upgradable" -> R.string.series_st_upgrade; "downloading" -> R.string.series_st_downloading
    "wanted" -> R.string.series_st_wanted; "unaired" -> if (movie) R.string.movie_st_unreleased else R.string.series_st_unaired; else -> R.string.series_st_unmonitored
})

fun statusIcon(st: String?): Icon? = when (st) {
    "have" -> Icon.Check; "upgradable" -> Icon.Refresh; "downloading" -> Icon.Download; "wanted" -> Icon.Search; "unaired" -> Icon.Clock; else -> null
}

/** Why the last search found nothing. */
fun Context.lastText(last: String?) = getString(when (last) {
    "none" -> R.string.series_last_none; "unsuitable" -> R.string.series_last_unsuitable; "noclient" -> R.string.series_last_noclient
    "noaddon" -> R.string.series_last_noaddon; "offline" -> R.string.series_last_offline; "nospace" -> R.string.series_last_nospace
    "error" -> R.string.series_last_error; "grabbed" -> R.string.series_last_grabbed; "busy" -> R.string.series_last_busy; else -> R.string.series_not_looked
})

/** The state of a download started by Aurel. */
fun requestState(state: String): Pair<Tone, Int> = when (state) {
    "downloading" -> Tone.Warning to R.string.lib_state_downloading
    "downloaded" -> Tone.Primary to R.string.lib_state_soon
    "partial" -> Tone.Warning to R.string.lib_state_partial
    "organized" -> Tone.Success to R.string.lib_state_done
    "failed" -> Tone.Error to R.string.lib_state_failed
    else -> Tone.Neutral to R.string.lib_state_removed
}

/** What holds the downloads back, for the banner of the Library and Downloads screens. */
fun holdText(reason: String): Int = when (reason) {
    HoldCore.WIFI -> R.string.hold_wifi; HoldCore.BATTERY -> R.string.hold_battery; else -> R.string.hold_heat
}
