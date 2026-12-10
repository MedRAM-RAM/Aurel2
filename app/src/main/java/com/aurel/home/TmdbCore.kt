package com.aurel.home

import org.json.JSONObject
import java.net.URLEncoder

/**
 * Matching titles read from file names against TMDB (themoviedb.org), with the user's own free API key.
 * Names come back in English; a file named in another language still matches through the original title.
 * Pure: [Tmdb] does the requests.
 */
object TmdbCore {
    const val API = "https://api.themoviedb.org/3"

    data class Hit(val tmdbId: Int, val title: String, val original: String, val year: Int?)

    /** A v4 read access token (a JWT, sent as a Bearer header) or a v3 API key (sent as api_key). */
    fun isBearer(key: String) = key.trim().startsWith("eyJ")

    fun searchUrl(key: String, name: String, year: Int?, type: String): String {
        val kind = if (type == "series") "tv" else "movie"
        val yearParam = if (year == null) "" else if (kind == "tv") "&first_air_date_year=$year" else "&year=$year"
        return "$API/search/$kind?query=${URLEncoder.encode(name, "UTF-8")}$yearParam&language=en-US&include_adult=false" + auth(key)
    }

    fun externalIdsUrl(key: String, tmdbId: Int, type: String) = "$API/${if (type == "series") "tv" else "movie"}/$tmdbId/external_ids?" + auth(key).removePrefix("&")

    private fun auth(key: String) = if (isBearer(key)) "" else "&api_key=${URLEncoder.encode(key.trim(), "UTF-8")}"

    fun parseSearch(o: JSONObject, type: String): List<Hit> {
        val arr = o.optJSONArray("results") ?: return emptyList()
        val tv = type == "series"
        return (0 until arr.length()).mapNotNull { i ->
            val r = arr.optJSONObject(i) ?: return@mapNotNull null
            val title = r.optString(if (tv) "name" else "title").ifEmpty { return@mapNotNull null }
            val date = r.optString(if (tv) "first_air_date" else "release_date")
            Hit(r.optInt("id"), title, r.optString(if (tv) "original_name" else "original_title"), date.take(4).toIntOrNull())
        }
    }

    /** Same normalized title (English or original), year within one when both are known. Nothing rather than a guess. */
    fun best(hits: List<Hit>, name: String, year: Int?): Hit? {
        val want = MediaNameCore.normalize(name)
        if (want.isEmpty()) return null
        fun yearOk(h: Hit) = year == null || h.year == null || kotlin.math.abs(h.year - year) <= 1
        return hits.firstOrNull { h -> yearOk(h) && (MediaNameCore.normalize(h.title) == want || MediaNameCore.normalize(h.original) == want) }
    }

    fun imdbOf(o: JSONObject): String? = o.optString("imdb_id").takeIf { OrganizerCore.IMDB.matches(it) }
}
