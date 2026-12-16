package com.aurel.home

import android.net.Uri
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.util.Base64

/**
 * Trakt for the app: the user's own Trakt application (Client ID only, PKCE sign-in, no secret), token refresh and
 * calls. Tokens are kept encrypted in [Config] and never appear in a URL or a log line. Every call blocks: run it off the UI thread.
 */
class Trakt(private val cfg: Config) {
    class Failure(val code: Int, message: String) : Exception(message)

    val hasClientId get() = cfg.traktClientId.isNotEmpty()
    val connected get() = hasClientId && cfg.secret("trakt_refresh").isNotEmpty()

    // --- sign-in -----------------------------------------------------------------------------

    private fun random(bytes: Int) = ByteArray(bytes).also { SecureRandom().nextBytes(it) }.let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }

    /** The page where the user allows the app; [redirect] must be listed in the user's Trakt application. */
    fun authorizeUrl(redirect: String): String {
        if (!hasClientId) throw IllegalStateException("Enter the Client ID of your Trakt application first.")
        val verifier = random(48); val state = random(16)
        cfg.traktPending = JSONObject().put("verifier", verifier).put("state", state).put("redirect", redirect).toString()
        return TraktCore.authorizeUrl(cfg.traktClientId, redirect, state, verifier)
    }

    /** Finishes "aurel://trakt?code=…&state=…"; null on success, else a message. */
    fun finishFromRedirect(uri: Uri?): String? {
        if (uri == null) return "Trakt did not send a code."
        uri.getQueryParameter("error")?.let { return "Trakt: $it" }
        val pending = runCatching { JSONObject(cfg.traktPending) }.getOrNull() ?: return "Start the sign-in again."
        if (uri.getQueryParameter("state") != pending.optString("state")) return "This sign-in was not started here. Try again."
        return exchange(uri.getQueryParameter("code"), pending)
    }

    fun finishFromPaste(pasted: String): String? {
        val pending = runCatching { JSONObject(cfg.traktPending) }.getOrNull() ?: return "Start the sign-in again."
        return exchange(TraktCore.codeFrom(pasted), pending)
    }

    private fun exchange(code: String?, pending: JSONObject): String? = try {
        if (code.isNullOrEmpty()) "No code."
        else {
            val body = JSONObject().put("code", code).put("client_id", cfg.traktClientId).put("redirect_uri", pending.optString("redirect", TraktCore.REDIRECT))
                .put("grant_type", "authorization_code").put("code_verifier", pending.optString("verifier"))
            val (status, text) = send("POST", "https://auth.trakt.tv/oauth/token", body.toString(), null)
            if (status != 200) "Trakt refused the sign-in (HTTP $status)"
            else {
                saveTokens(JSONObject(text)); cfg.traktPending = ""
                runCatching { cfg.traktUser = JSONObject(get("/users/settings")).optJSONObject("user")?.optString("username").orEmpty() }
                null
            }
        }
    } catch (e: Exception) { "Sign-in failed: ${e.message}" }

    private fun saveTokens(t: JSONObject) {
        cfg.putSecret("trakt_access", t.getString("access_token"))
        t.optString("refresh_token").takeIf { it.isNotEmpty() }?.let { cfg.putSecret("trakt_refresh", it) }
        cfg.traktExpires = (t.optLong("created_at", System.currentTimeMillis() / 1000) + t.optLong("expires_in", 7 * 86400L)) * 1000L
    }

    fun disconnect() {
        val token = cfg.secret("trakt_access"); val id = cfg.traktClientId
        cfg.putSecret("trakt_access", ""); cfg.putSecret("trakt_refresh", ""); cfg.traktExpires = 0; cfg.traktUser = ""; cfg.traktPending = ""
        if (token.isNotEmpty() && id.isNotEmpty()) Thread({
            runCatching { send("POST", "https://auth.trakt.tv/oauth/revoke", JSONObject().put("token", token).put("client_id", id).toString(), null) }
        }, "trakt-revoke").start()
    }

    /** Refresh tokens are single use: the new pair replaces the old one. */
    @Synchronized private fun refresh(): Boolean = try {
        val rt = cfg.secret("trakt_refresh")
        if (rt.isEmpty()) false else {
            val body = JSONObject().put("refresh_token", rt).put("client_id", cfg.traktClientId).put("redirect_uri", TraktCore.REDIRECT).put("grant_type", "refresh_token")
            val (status, text) = send("POST", "https://auth.trakt.tv/oauth/token", body.toString(), null)
            if (status == 200) { saveTokens(JSONObject(text)); true }
            else { if (status == 400 || status == 401) { cfg.putSecret("trakt_access", ""); cfg.putSecret("trakt_refresh", "") }; false }
        }
    } catch (_: Exception) { false }

    // --- calls -------------------------------------------------------------------------------

    fun get(path: String): String = call("GET", path, null)
    fun post(path: String, json: String): String = call("POST", path, json, auth = true)

    private fun call(method: String, path: String, json: String?, auth: Boolean = connected): String {
        if (!hasClientId) throw Failure(0, "Enter the Client ID of your Trakt application first.")
        if (auth && System.currentTimeMillis() > cfg.traktExpires - 86_400_000L) refresh()
        for (attempt in 0 until 3) {
            val token = if (auth) cfg.secret("trakt_access").takeIf { it.isNotEmpty() } ?: throw Failure(401, "Trakt is not connected.") else null
            val (status, text) = send(method, "https://api.trakt.tv$path", json, token)
            if (status == 401 && auth && attempt == 0 && refresh()) continue
            if (status == 429 && attempt < 2) { Thread.sleep(1500L * (attempt + 1)); continue }
            if (status >= 400) throw Failure(status, "Trakt HTTP $status ($method ${path.substringBefore('?')})")
            return text
        }
        throw Failure(0, "Trakt did not answer.")
    }

    private fun send(method: String, url: String, json: String?, token: String?): Pair<Int, String> {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000; conn.readTimeout = 30_000; conn.requestMethod = method
        conn.setRequestProperty("Content-Type", "application/json"); conn.setRequestProperty("Accept", "application/json")
        conn.setRequestProperty("User-Agent", "Aurel/1.0"); conn.setRequestProperty("trakt-api-version", "2")
        conn.setRequestProperty("trakt-api-key", cfg.traktClientId)
        token?.let { conn.setRequestProperty("Authorization", "Bearer $it") }
        try {
            if (json != null) { conn.doOutput = true; conn.outputStream.use { it.write(json.toByteArray()) } }
            val status = conn.responseCode
            val stream = if (status >= 400) conn.errorStream else conn.inputStream
            return status to (stream?.use { it.readBytes().toString(Charsets.UTF_8) } ?: "")
        } finally { conn.disconnect() }
    }

    // --- the Download list -------------------------------------------------------------------

    /** Makes sure a private list called "Download" exists and remembers its slug. Returns the slug. */
    fun ensureDownloadList(): String {
        val lists = org.json.JSONArray(get("/users/me/lists"))
        for (i in 0 until lists.length()) {
            val l = lists.optJSONObject(i) ?: continue
            if (l.optString("name").equals(TraktCore.DOWNLOAD_LIST, true)) return l.optJSONObject("ids")?.optString("slug").orEmpty().also { cfg.traktListSlug = it }
        }
        val made = JSONObject(post("/users/me/lists", JSONObject().put("name", TraktCore.DOWNLOAD_LIST).put("privacy", "private").put("display_numbers", false).toString()))
        return made.optJSONObject("ids")?.optString("slug").orEmpty().also { cfg.traktListSlug = it }
    }
}
