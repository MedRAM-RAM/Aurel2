package com.aurel.home

import org.json.JSONArray
import org.json.JSONObject

/** Discover's pure rules: sorting and filtering a list of titles, recent searches and the Watch later list. */
object DiscoverCore {
    enum class Sort { DEFAULT, NEWEST, OLDEST, NAME }
    enum class Era { ANY, NEW, TENS, NOUGHTS, OLDER }

    fun eraOf(year: Int?): Era = when {
        year == null -> Era.ANY
        year >= 2020 -> Era.NEW
        year >= 2010 -> Era.TENS
        year >= 2000 -> Era.NOUGHTS
        else -> Era.OLDER
    }

    /** Titles from [era] only (titles without a year are hidden while an era is chosen), then ordered by [sort]. */
    fun apply(list: List<StremioCore.MetaPreview>, sort: Sort, era: Era): List<StremioCore.MetaPreview> {
        val kept = if (era == Era.ANY) list else list.filter { it.year != null && eraOf(it.year) == era }
        return when (sort) {
            Sort.DEFAULT -> kept
            Sort.NEWEST -> kept.sortedWith(compareByDescending<StremioCore.MetaPreview> { it.year != null }.thenByDescending { it.year ?: 0 })
            Sort.OLDEST -> kept.sortedWith(compareByDescending<StremioCore.MetaPreview> { it.year != null }.thenBy { it.year ?: 0 })
            Sort.NAME -> kept.sortedBy { it.name.lowercase() }
        }
    }

    /** Local Watch later search. Ignore accents, Arabic vowel marks and kashida. */
    fun searchSaved(saved: List<StremioCore.MetaPreview>, query: String): List<StremioCore.MetaPreview> {
        if (query.isBlank()) return saved
        fun key(text: String) = MediaNameCore.normalize(text.replace("ـ", ""))
        val terms = query.trim().split(Regex("\\s+")).map(::key).filter { it.isNotEmpty() }
        return saved.filter { m ->
            val name = key(m.name)
            terms.isNotEmpty() && terms.all { it in name || it == m.year?.toString() }
        }
    }

    /** Stop paginating when an addon ignores the offset and repeats a page. */
    fun appendPage(items: MutableList<StremioCore.MetaPreview>, page: List<StremioCore.MetaPreview>): Boolean {
        val seen = items.mapTo(hashSetOf()) { it.type to it.id }
        return items.addAll(page.filter { seen.add(it.type to it.id) })
    }

    const val HISTORY_MAX = 5

    /** [query] goes first; an earlier copy (any letter case) is dropped and only the newest [HISTORY_MAX] stay. */
    fun remember(history: List<String>, query: String): List<String> {
        val q = query.trim()
        if (q.isEmpty()) return history
        return (listOf(q) + history.filterNot { it.equals(q, ignoreCase = true) }).take(HISTORY_MAX)
    }

    fun historyFromJson(text: String?): List<String> = runCatching {
        val a = JSONArray(text ?: "[]")
        (0 until a.length()).map { a.getString(it) }.filter { it.isNotBlank() }.take(HISTORY_MAX)
    }.getOrDefault(emptyList())

    fun historyToJson(history: List<String>): String = JSONArray(history).toString()

    const val WATCH_LATER_MAX = 200

    /** Adds [item] at the top, or removes it when it is already saved. */
    fun toggle(saved: List<StremioCore.MetaPreview>, item: StremioCore.MetaPreview): List<StremioCore.MetaPreview> =
        if (saved.any { it.id == item.id }) saved.filterNot { it.id == item.id } else (listOf(item) + saved).take(WATCH_LATER_MAX)

    fun watchLaterToJson(saved: List<StremioCore.MetaPreview>): String = JSONArray(saved.map {
        JSONObject().put("id", it.id).put("type", it.type).put("name", it.name).apply {
            it.year?.let { y -> put("year", y) }; it.poster?.let { p -> put("poster", p) }
        }
    }).toString()

    fun watchLaterFromJson(text: String?): List<StremioCore.MetaPreview> = runCatching {
        val a = JSONArray(text ?: "[]")
        (0 until a.length()).mapNotNull { i ->
            val o = a.getJSONObject(i)
            val id = o.optString("id"); val name = o.optString("name")
            if (id.isEmpty() || name.isEmpty()) null
            else StremioCore.MetaPreview(id, o.optString("type"), name, o.optInt("year", 0).takeIf { it > 0 }, o.optString("poster").ifEmpty { null }, null)
        }
    }.getOrDefault(emptyList())

    /** A YouTube link for the first trailer an addon lists ("trailers": [{"source": "<id>"}] or "trailerStreams": [{"ytId": "<id>"}]). */
    fun trailerUrl(meta: JSONObject): String? {
        val id = listOf("trailerStreams" to "ytId", "trailers" to "source").firstNotNullOfOrNull { (list, key) ->
            val a = meta.optJSONArray(list) ?: return@firstNotNullOfOrNull null
            (0 until a.length()).firstNotNullOfOrNull { a.optJSONObject(it)?.optString(key)?.takeIf { v -> Regex("[A-Za-z0-9_-]{6,20}").matches(v) } }
        }
        return id?.let { "https://www.youtube.com/watch?v=$it" }
    }
}
