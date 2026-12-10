package com.aurel.home

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** TMDB requests ([TmdbCore]); only made when the user saved a key. */
object Tmdb {
    private fun get(url: String, key: String): JSONObject {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000; c.readTimeout = 10_000
        c.setRequestProperty("Accept", "application/json")
        if (TmdbCore.isBearer(key)) c.setRequestProperty("Authorization", "Bearer ${key.trim()}")
        try {
            val code = c.responseCode
            if (code == 401) throw IOException("TMDB refused the key")
            if (code != 200) throw IOException("$code from TMDB")
            return JSONObject(c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) })
        } finally { c.disconnect() }
    }

    /** The title with its IMDb id, or null when TMDB has no exact match. */
    fun identify(key: String, name: String, year: Int?, type: String): StremioCore.MetaPreview? {
        var hit = TmdbCore.best(TmdbCore.parseSearch(get(TmdbCore.searchUrl(key, name, year, type), key), type), name, year)
        if (hit == null && year != null) hit = TmdbCore.best(TmdbCore.parseSearch(get(TmdbCore.searchUrl(key, name, null, type), key), type), name, year)
        hit ?: return null
        val imdb = TmdbCore.imdbOf(get(TmdbCore.externalIdsUrl(key, hit.tmdbId, type), key)) ?: return null
        return StremioCore.MetaPreview(imdb, type, hit.title, hit.year, null, null)
    }

    /** Checks a key with a known title; throws with the reason when it doesn't work. */
    fun test(key: String): String = identify(key, "Inception", 2010, "movie")?.let { "${it.name} (${it.year})" } ?: throw IOException("TMDB answered, but found nothing")
}
