package com.aurel.home

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Base64

/** Trakt's pure rules: sign-in addresses, reading its lists, which Download-list titles are new, and playback in other players. */
object TraktCore {
    const val REDIRECT = "aurel://trakt"
    const val REDIRECT_OOB = "urn:ietf:wg:oauth:2.0:oob"
    const val DOWNLOAD_LIST = "Download"
    const val MAX_TRIES = 12

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private val b64 = Base64.getUrlEncoder().withoutPadding()

    fun challenge(verifier: String): String = b64.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

    fun authorizeUrl(clientId: String, redirect: String, state: String, verifier: String) =
        "https://auth.trakt.tv/oauth/authorize?response_type=code&client_id=${enc(clientId)}&redirect_uri=${enc(redirect)}" +
            "&state=${enc(state)}&code_challenge=${enc(challenge(verifier))}&code_challenge_method=S256"

    /** The code from a pasted code or a whole address ("aurel://trakt?code=abc&state=x"). */
    fun codeFrom(pasted: String): String {
        val t = pasted.trim()
        val i = t.indexOf("code=")
        return if (i >= 0) t.substring(i + 5).substringBefore('&') else t
    }

    // --- shelves in Discover ----------------------------------------------------------------------

    class Shelf(val id: String, val name: String, val movie: String, val series: String, val paged: Boolean, val signedIn: Boolean)

    val shelves = listOf(
        Shelf("trending", "Trending on Trakt", "/movies/trending", "/shows/trending", true, false),
        Shelf("anticipated", "Coming soon", "/movies/anticipated", "/shows/anticipated", true, false),
        Shelf("recommended", "Recommended for you", "/recommendations/movies", "/recommendations/shows", false, true),
    )

    /** The Trakt address for page [skip]/[PAGE] of a shelf, or null when it does not exist. */
    fun shelfPath(id: String, type: String, skip: Int): String? {
        val s = shelves.firstOrNull { it.id == id } ?: return null
        val base = if (type == "movie") s.movie else if (type == "series") s.series else return null
        return "$base?limit=$PAGE" + if (s.paged) "&page=${skip / PAGE + 1}" else ""
    }

    const val PAGE = 20

    fun poster(imdb: String) = "https://images.metahub.space/poster/medium/$imdb/img"

    /** Titles with an IMDb id from a Trakt array of bare titles or of {movie: …} / {show: …} wrappers. */
    fun titles(arr: JSONArray?, defaultType: String): List<StremioCore.MetaPreview> {
        if (arr == null) return emptyList()
        val out = ArrayList<StremioCore.MetaPreview>()
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: continue
            val movie = e.optJSONObject("movie"); val show = e.optJSONObject("show")
            val (o, type) = when {
                movie != null -> movie to "movie"
                show != null -> show to "series"
                else -> e to defaultType
            }
            val imdb = o.optJSONObject("ids")?.optString("imdb", "").orEmpty()
            if (!OrganizerCore.IMDB.matches(imdb) || o.optString("title").isEmpty()) continue
            out += StremioCore.MetaPreview(imdb, type, o.optString("title"), o.optInt("year", 0).takeIf { it > 0 }, poster(imdb), null)
        }
        return out.distinctBy { it.id }
    }

    // --- the Download list ------------------------------------------------------------------------

    /** Titles of the Download list to start now: not handled yet, and tried fewer than [MAX_TRIES] times. */
    fun due(list: List<StremioCore.MetaPreview>, handled: Set<String>, tries: Map<String, Int>): List<StremioCore.MetaPreview> =
        list.filter { it.id !in handled && (tries[it.id] ?: 0) < MAX_TRIES }

    fun mapFromJson(text: String?): Map<String, Int> = runCatching {
        val o = JSONObject(text ?: "{}"); o.keys().asSequence().associateWith { o.optInt(it) }
    }.getOrDefault(emptyMap())

    fun setFromJson(text: String?): Set<String> = runCatching {
        val a = JSONArray(text ?: "[]"); (0 until a.length()).map { a.getString(it) }.toSet()
    }.getOrDefault(emptySet())

    // --- playback in other players ----------------------------------------------------------------

    class Playing(val name: String, val year: Int, val season: Int, val episode: Int) {
        val isEpisode get() = season >= 0 && episode >= 0
        val key get() = "${normalize(name)}|$year|$season|$episode"
    }

    private val SE = Regex("""(?i)(?<![A-Za-z0-9])S(\d{1,2})\s*[:.\-_ ]?\s*E(\d{1,3})(?![0-9])""")
    private val X = Regex("""(?i)(?<![0-9])(\d{1,2})x(\d{1,3})(?![0-9])""")
    private val LONG = Regex("""(?i)season\s*(\d{1,2})\D{1,8}episode\s*(\d{1,3})""")
    private val YEAR = Regex("""[(\[]((?:19|20)\d{2})[)\]]""")
    private const val SEPARATORS = " -–—:|·.,_"

    fun normalize(s: String) = buildString { for (ch in s.lowercase()) if (Character.isLetterOrDigit(ch)) append(ch) }

    private fun clean(s: String): String {
        var t = YEAR.replace(s, " ").trim()
        if (!t.contains(' ')) t = t.replace('.', ' ').replace('_', ' ')
        return t.trim { it in SEPARATORS || it.isWhitespace() }
    }

    private fun year(s: String) = YEAR.find(s)?.groupValues?.get(1)?.toIntOrNull() ?: 0

    /** "Show Name S02E05", "Show - 2x05", a subtitle "Season 2 Episode 5" or a plain movie title; null when empty. */
    fun parsePlaying(title: String, subtitle: String = ""): Playing? {
        val t = title.trim(); val s = subtitle.trim()
        for (src in listOf(t, s)) {
            val m = SE.find(src) ?: X.find(src) ?: LONG.find(src) ?: continue
            var name = if (src === t) clean(t.substring(0, m.range.first)) else clean(t)
            if (name.isEmpty()) name = clean(s.substringBefore(m.value))
            if (name.isEmpty()) return null
            return Playing(name, year(t).takeIf { it > 0 } ?: year(s), m.groupValues[1].toInt(), m.groupValues[2].toInt())
        }
        val name = clean(t)
        return if (name.isEmpty()) null else Playing(name, year(t), -1, -1)
    }

    /** The Trakt search result that is this title: same name, and a year within one for films. Returns its "ids" object. */
    fun match(results: JSONArray, t: Playing): JSONObject? {
        val kind = if (t.isEpisode) "show" else "movie"
        val want = normalize(t.name)
        for (i in 0 until results.length()) {
            val o = results.optJSONObject(i)?.optJSONObject(kind) ?: continue
            if (normalize(o.optString("title")) != want) continue
            val yr = o.optInt("year")
            if (!t.isEpisode && t.year > 0 && yr > 0 && Math.abs(yr - t.year) > 1) continue
            return o.optJSONObject("ids")
        }
        return null
    }

    fun scrobbleBody(ids: JSONObject, t: Playing, percent: Double): JSONObject {
        val p = percent.coerceIn(0.0, 100.0)
        return if (t.isEpisode) JSONObject().put("show", JSONObject().put("ids", ids))
            .put("episode", JSONObject().put("season", t.season).put("number", t.episode)).put("progress", p)
        else JSONObject().put("movie", JSONObject().put("ids", ids)).put("progress", p)
    }

    enum class Act { START, PAUSE, STOP }
    class Step(val act: Act, val key: String, val percent: Double)
    class Play(val key: String, val paused: Boolean, val percent: Double)

    /** What to tell Trakt when the playing session changes from [prev] to [now] (null: nothing playing). */
    fun steps(prev: Play?, now: Play?): List<Step> = when {
        prev == null && now == null -> emptyList()
        prev == null -> if (now!!.paused) emptyList() else listOf(Step(Act.START, now.key, now.percent))
        now == null -> listOf(Step(Act.STOP, prev.key, prev.percent))
        prev.key != now.key -> listOf(Step(Act.STOP, prev.key, prev.percent)) + if (now.paused) emptyList() else listOf(Step(Act.START, now.key, now.percent))
        !prev.paused && now.paused -> listOf(Step(Act.PAUSE, now.key, now.percent))
        prev.paused && !now.paused -> listOf(Step(Act.START, now.key, now.percent))
        else -> emptyList()
    }

    fun percent(positionMs: Long, durationMs: Long) = if (durationMs <= 0) 0.0 else (positionMs * 100.0 / durationMs).coerceIn(0.0, 100.0)
}
