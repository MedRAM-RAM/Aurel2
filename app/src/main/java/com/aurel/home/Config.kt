package com.aurel.home

import android.content.Context

/** User settings, persisted in private SharedPreferences. */
class Config(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("config", Context.MODE_PRIVATE)
    /** Tokens and passwords, encrypted with a keystore key (older plaintext values move over on read). */
    private val secrets = SecretStore(prefs)

    /**
     * App language: [LocaleCore.SYSTEM] follows the phone, [LocaleCore.ENGLISH] and
     * [LocaleCore.PORTUGUESE_BRAZIL] and [LocaleCore.ARABIC] pin it. Read by [MobileActivity] before the screen is built.
     */
    var language: String
        get() = LocaleCore.normalize(prefs.getString("language", LocaleCore.DEFAULT))
        set(v) = prefs.edit().putString("language", LocaleCore.normalize(v)).apply()

    /** Native phone interface only: system, light, dark or oled (true black for OLED screens). */
    var appearance: String
        get() = prefs.getString("appearance", "system")!!
        set(v) = prefs.edit().putString("appearance", v).apply()

    /** Native phone interface only: colours from the wallpaper on Android 12+. */
    var dynamicColor: Boolean
        get() = prefs.getBoolean("dynamic_color", true)
        set(v) = prefs.edit().putBoolean("dynamic_color", v).apply()

    /** Overview only: hold the screen on, for a phone used as a status display. Off lets it time out. */
    var keepScreenOn: Boolean
        get() = prefs.getBoolean("keep_screen_on", false)
        set(v) = prefs.edit().putBoolean("keep_screen_on", v).apply()

    /** Switch an untouched Overview to a dim, drifting standby view (see [BurnIn]). */
    var burnInProtection: Boolean
        get() = prefs.getBoolean("burn_in", true)
        set(v) = prefs.edit().putBoolean("burn_in", v).apply()

    /** Minutes without a touch before the standby view. */
    var standbyMinutes: Int
        get() = prefs.getInt("standby_minutes", BurnIn.DEFAULT_MINUTES).coerceIn(1, 60)
        set(v) = prefs.edit().putInt("standby_minutes", v.coerceIn(1, 60)).apply()

    /** The Stremio addon that serves the library to Stremio on the home network (see [LibraryAddon]). */
    var libraryAddon: Boolean
        get() = prefs.getBoolean("library_addon", false)
        set(v) = prefs.edit().putBoolean("library_addon", v).apply()

    /** The secret part of the library addon's address, generated on first use. */
    var libraryAddonKey: String
        get() = secrets.get("library_addon_key")
            ?: if (secrets.unreadable("library_addon_key")) "" else randomKey().also { secrets.put("library_addon_key", it) }
        set(v) = secrets.put("library_addon_key", v)

    fun randomKey(): String {
        val alphabet = "abcdefghijkmnpqrstuvwxyz23456789"
        val rnd = java.security.SecureRandom()
        return (1..24).map { alphabet[rnd.nextInt(alphabet.length)] }.joinToString("")
    }

    /** How the organizer puts a finished download in the library: "link" (keeps seeding, no extra space when it can) or "move". */
    var organizeMethod: String
        get() = prefs.getString("organize_method", "link")!!.takeIf { it in setOf("link", "move") } ?: "link"
        set(v) = prefs.edit().putString("organize_method", v).apply()

    /** Organize finished downloads on its own, every few minutes. */
    var organizeAuto: Boolean
        get() = prefs.getBoolean("organize_auto", true)
        set(v) = prefs.edit().putBoolean("organize_auto", v).apply()

    /** Confirm untracked downloads against Cinemeta before filing them. */
    var organizeLookup: Boolean
        get() = prefs.getBoolean("organize_lookup", true)
        set(v) = prefs.edit().putBoolean("organize_lookup", v).apply()

    /** Remove a torrent from its client once it is in the library (its library copy stays). */
    var removeFinished: Boolean
        get() = prefs.getBoolean("remove_finished", false)
        set(v) = prefs.edit().putBoolean("remove_finished", v).apply()

    /** Subtitle languages to fetch from subtitle addons after organizing, e.g. "ara,eng"; empty for none. */
    var subtitleLangs: String
        get() = prefs.getString("subtitle_langs", "")!!
        set(v) = prefs.edit().putString("subtitle_langs", v).apply()

    /** Discover: the largest resolution picked on its own (0: no limit). */
    var streamMaxResolution: Int
        get() = prefs.getInt("stream_max_res", 1080)
        set(v) = prefs.edit().putInt("stream_max_res", v).apply()

    /** Discover: the largest download picked on its own, in GB (0: no limit). */
    var streamMaxSizeGb: Int
        get() = prefs.getInt("stream_max_gb", 0)
        set(v) = prefs.edit().putInt("stream_max_gb", v).apply()

    /** "auto" (qBittorrent if installed, else aria2), "qbittorrent" or "aria2". */
    var torrentClient: String
        get() = prefs.getString("torrent_client", "auto")!!
        set(v) = prefs.edit().putString("torrent_client", v).apply()

    /** Set while an update from the dashboard installs, so the server comes back afterwards. */
    var resumeAfterUpdate: Boolean
        get() = prefs.getBoolean("resume_after_update", false)
        // commit(), not apply(): the process is killed as soon as the update installs.
        set(v) { prefs.edit().putBoolean("resume_after_update", v).commit() }

    var autostart: Boolean
        get() = prefs.getBoolean("autostart", true)
        set(v) = prefs.edit().putBoolean("autostart", v).apply()

    /** Host folder for an app's bulk data, or null to keep it inside Alpine. */
    fun storageDir(app: AppDef): String? = prefs.getString("storage.${app.storageKey}", null)

    fun setStorageDir(app: AppDef, dir: String?) =
        prefs.edit().apply {
            if (dir == null) remove("storage.${app.storageKey}") else putString("storage.${app.storageKey}", dir)
        }.apply()

    /** Installed apps the user switched off; they stay installed but don't run. */
    fun isDisabled(id: String) = prefs.getBoolean("disabled.$id", false)

    fun setDisabled(id: String, off: Boolean) = prefs.edit().putBoolean("disabled.$id", off).apply()

    /** Password for the web dashboard, generated on first use. */
    var dashboardPassword: String
        // An unreadable one is not replaced: no password matches "" until the keystore recovers
        // or the user sets a new password on the phone.
        get() = secrets.get("dashboard_password")
            ?: if (secrets.unreadable("dashboard_password")) "" else randomPassword().also { secrets.put("dashboard_password", it) }
        set(value) = secrets.put("dashboard_password", value)

    private fun randomPassword(): String {
        val alphabet = "abcdefghijkmnpqrstuvwxyz23456789"
        val rnd = java.security.SecureRandom()
        return (1..12).map { alphabet[rnd.nextInt(alphabet.length)] }.chunked(4)
            .joinToString("-") { it.joinToString("") }
    }

    /** Expiring hashed sessions and failed-password counters. Legacy sessions require a new login. */
    var dashboardAuth: String
        get() = prefs.getString("dashboard_auth_v2", "{}")!!
        set(v) {
            // Persist before accepting a new session or another attempt, including across process death.
            check(prefs.edit().remove("dashboard_sessions").putString("dashboard_auth_v2", v).commit()) {
                "Could not persist authentication state"
            }
        }

    val dashboardPort: Int get() = 8800

    /** DNS servers for Alpine and apps, comma-separated; empty uses the network's (see [DnsConfig]). */
    var appsDns: String
        get() = prefs.getString("apps_dns", "")!!
        set(v) = prefs.edit().putString("apps_dns", v).apply()

    companion object {
        /** Ports an app may listen on, minus the one Aurel itself uses. */
        fun validPort(port: Int) = port in 1024..65535 && port != 8800 && port != LibraryAddon.PORT
    }
}
