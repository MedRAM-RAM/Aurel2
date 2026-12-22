package com.aurel.home

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import org.json.JSONObject

internal object UpdateCore {
    private val tagPattern = Regex("""v[0-9]+(?:\.[0-9]+){1,3}(?:-[A-Za-z0-9.-]+)?""")

    fun allowed(mode: String, wifi: Boolean, metered: Boolean) =
        mode == "any" || (mode == "wifi" && wifi && !metered)

    fun asset(release: JSONObject, abi: String, stableOnly: Boolean): JSONObject? {
        val tag = release.optString("tag_name")
        if (!tagPattern.matches(tag) || release.optBoolean("draft")) return null
        if (stableOnly && (release.optBoolean("prerelease") || '-' in tag)) return null
        val assets = release.optJSONArray("assets") ?: return null
        val name = "aurel-${tag.removePrefix("v")}"
        for (variant in listOf(abi, "universal")) {
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                if (asset.optString("name") == "$name-$variant.apk" && asset.optString("state", "uploaded") == "uploaded") return asset
            }
        }
        return null
    }

    fun copyVerified(input: InputStream, output: OutputStream, size: Long, hash: String, progress: (Long) -> Unit) {
        if (size <= 0 || !hash.matches(Regex("[a-fA-F0-9]{64}"))) throw IOException("Missing update size or checksum")
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(65536)
        var done = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            done += n
            if (done > size) throw IOException("Update exceeds the published size")
            digest.update(buf, 0, n)
            output.write(buf, 0, n)
            progress(done)
        }
        if (done != size) throw IOException("Incomplete update")
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (!hash.equals(actual, ignoreCase = true)) throw IOException("The download doesn't match its checksum")
    }
}
