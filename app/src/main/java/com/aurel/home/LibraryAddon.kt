package com.aurel.home

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest

/**
 * A Stremio addon for the home network: the organized library (Movies and Shows) in Stremio, played
 * straight from the phone. Titles with an IMDb id also get an "Aurel" stream on their usual Stremio
 * page. The address carries a secret key (http://<phone>:7070/<key>/manifest.json); wrong keys get 404.
 */
class LibraryAddon(private val key: () -> String, private val library: Library) {
    private var http: Http? = null

    val running get() = http != null

    @Synchronized fun start() {
        if (http != null) return
        http = Http(PORT, threads = 8, handler = ::handle).also { it.start() }
    }

    @Synchronized fun stop() { http?.stop(); http = null }

    private fun handle(r: Request): Response {
        val seg = r.path.trim('/').split('/').map { URLDecoder.decode(it, "UTF-8") }
        val k = key()
        if (r.method != "GET" || seg.isEmpty() || k.isEmpty() || !MessageDigest.isEqual(seg[0].toByteArray(), k.toByteArray())) return Response.error(404, "not found")
        val rest = seg.drop(1)
        val host = r.headers["host"]?.takeIf { Regex("""[\w.\-\[\]:]+""").matches(it) } ?: "127.0.0.1:$PORT"
        val base = "http://$host/${URLEncoder.encode(k, "UTF-8")}"
        val out = LibraryIndex.answer(rest, library.items(), base)
        if (out is File) return FileServe.serve(r, out)
        val json = out as? JSONObject ?: return Response.error(404, "not found")
        return Response.json(json, headers = CORS + ("Cache-Control" to "max-age=60"))
    }

    companion object {
        const val PORT = 7070
        val CORS = mapOf("Access-Control-Allow-Origin" to "*", "Access-Control-Allow-Headers" to "*")
    }
}

/** Sends a file with byte ranges, so players can seek. */
object FileServe {
    private val RANGE = Regex("""bytes=(\d*)-(\d*)""")

    fun serve(r: Request, f: File): Response {
        if (!f.isFile) return Response.error(404, "not found")
        val size = f.length()
        val type = when (MediaNameCore.extension(f.name)) {
            "mp4", "m4v" -> "video/mp4"; "mkv" -> "video/x-matroska"; "webm" -> "video/webm"; "avi" -> "video/x-msvideo"
            "srt" -> "application/x-subrip"; "vtt" -> "text/vtt"; else -> "application/octet-stream"
        }
        val headers = mutableMapOf("Accept-Ranges" to "bytes") + LibraryAddon.CORS
        var start = 0L; var end = size - 1; var status = 200
        val extra = HashMap<String, String>()
        r.headers["range"]?.let { range ->
            val m = RANGE.matchEntire(range.trim()) ?: return@let
            val (a, b) = m.destructured
            when {
                a.isEmpty() && b.isNotEmpty() -> start = maxOf(0, size - b.toLong())
                a.isNotEmpty() -> { start = a.toLong(); if (b.isNotEmpty()) end = minOf(end, b.toLong()) }
                else -> return@let
            }
            if (start > end || start >= size) return Response(416, ByteArray(0), headers = mapOf("Content-Range" to "bytes */$size"))
            status = 206; extra["Content-Range"] = "bytes $start-$end/$size"
        }
        val count = if (size == 0L) 0 else end - start + 1
        return Response(status, ByteArray(0), type, headers + extra, stream = { out ->
            java.io.RandomAccessFile(f, "r").use { raf ->
                raf.seek(start)
                val buf = ByteArray(1 shl 16); var left = count
                while (left > 0) {
                    val n = raf.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                    if (n < 0) break
                    out.write(buf, 0, n); left -= n
                }
            }
        }, length = count)
    }
}
