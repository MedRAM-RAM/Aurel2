package com.aurel.home

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * A small JSON state file, kept parsed in memory. Everyone in the process who asks [of] for the same path
 * shares one instance, so the running server and a screen working without it never overwrite each other.
 * A file that holds an array is seen as an object with that array under [ITEMS].
 */
class JsonFile private constructor(private val file: File) {
    private var text = ""
    private var stamp = Long.MIN_VALUE
    private var parsed = JSONObject()

    private fun parse(s: String): JSONObject =
        if (s.trimStart().startsWith("[")) JSONObject().put(ITEMS, JSONArray(s)) else JSONObject(s.ifBlank { "{}" })

    private fun refresh() {
        val now = if (file.isFile) file.lastModified() xor (file.length() shl 20) else 0L
        if (now == stamp) return
        text = if (now == 0L) "" else runCatching { file.readText() }.getOrDefault("")
        parsed = runCatching { parse(text) }.getOrElse {
            // Unreadable: keep the bytes aside instead of silently starting over on top of them.
            if (text.isNotBlank()) runCatching { file.copyTo(File(file.path + ".bad"), overwrite = true) }
            text = ""; JSONObject()
        }
        stamp = now
    }

    /** The current state. Shared: read it, never change it. */
    @Synchronized fun peek(): JSONObject { refresh(); return parsed }

    /** The current state as a private copy. */
    @Synchronized fun copy(): JSONObject { refresh(); return parse(text) }

    /** Changes a private copy and saves it when something changed. An exception in [block] saves nothing. */
    @Synchronized fun <T> edit(block: (JSONObject) -> T): T {
        val next = copy()
        val out = block(next)
        save(next)
        return out
    }

    @Synchronized fun save(next: JSONObject) {
        refresh()
        val body = if (next.length() == 1 && next.opt(ITEMS) is JSONArray) next.getJSONArray(ITEMS).toString() else next.toString()
        if (body == text) return
        val tmp = File(file.path + ".tmp")
        tmp.writeText(body)
        if (!tmp.renameTo(file)) { file.delete(); if (!tmp.renameTo(file)) throw IOException("Could not save ${file.name}") }
        text = body; parsed = parse(body)
        stamp = file.lastModified() xor (file.length() shl 20)
    }

    companion object {
        const val ITEMS = "items"
        private val open = ConcurrentHashMap<String, JsonFile>()
        fun of(file: File): JsonFile = open.getOrPut(file.absolutePath) { JsonFile(file) }
    }
}

/** The objects of an array field; empty when there is none. Changes nothing, so it is safe on a shared state. */
internal fun JSONObject.objects(key: String): List<JSONObject> = optJSONArray(key).objects()
internal fun JSONArray?.objects(): List<JSONObject> = this?.let { a -> (0 until a.length()).mapNotNull(a::optJSONObject) }.orEmpty()
/** The array field, made when missing: only for a private copy. */
internal fun JSONObject.array(key: String): JSONArray = optJSONArray(key) ?: JSONArray().also { put(key, it) }
/** A string field, or null when it is missing, empty or JSON null. */
internal fun JSONObject.strings(key: String): List<String> = optJSONArray(key)?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()

internal fun JSONObject.text(key: String): String? = if (isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }
internal fun JSONObject.drop(vararg keys: String): JSONObject { keys.forEach { remove(it) }; return this }

/** An error the user can do something about: [text] is the string to show, in the app's language. */
class Told(val text: Int, vararg val args: Any) : IllegalArgumentException("Told $text")
