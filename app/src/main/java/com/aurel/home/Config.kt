package com.aurel.home

import android.content.Context

/** User settings, persisted in private SharedPreferences. */
class Config(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("config", Context.MODE_PRIVATE)
    /** Tokens and passwords, encrypted with a keystore key (older plaintext values move over on read). */
    private val secrets = SecretStore(prefs)

    /**
     * App language: [LocaleCore.SYSTEM] follows the phone, [LocaleCore.ENGLISH] and
     * [LocaleCore.ENGLISH] and [LocaleCore.ARABIC] pin it. Read by [MobileActivity] before the screen is built.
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

    /** Download new versions of Aurel in the background: "off", "wifi" (unmetered networks only) or "any". Installing still asks you. */
    var autoUpdate: String
        get() = prefs.getString("auto_update", "wifi")!!.takeIf { it in setOf("off", "wifi", "any") } ?: "wifi"
        set(v) = prefs.edit().putString("auto_update", v).apply()

    /** The version the "update ready" notification was last shown for, so it is shown once. */
    var updateNotified: String
        get() = prefs.getString("update_notified", "")!!
        set(v) = prefs.edit().putString("update_notified", v).apply()

    /** Monitored series: search for wanted episodes and download them on their own. */
    var seriesAuto: Boolean
        get() = prefs.getBoolean("series_auto", true)
        set(v) = prefs.edit().putBoolean("series_auto", v).apply()

    /** Monitored series: look for a whole season as one pack before fetching episodes one by one. */
    var seriesPacks: Boolean
        get() = prefs.getBoolean("series_packs", true)
        set(v) = prefs.edit().putBoolean("series_packs", v).apply()

    /** Monitored series: a season pack needs at least this many seeders (episodes need [seriesMinSeeders]). */
    var seriesPackMinSeeders: Int
        get() = prefs.getInt("series_pack_min_seeders", 10)
        set(v) = prefs.edit().putInt("series_pack_min_seeders", v).apply()

    /** Monitored series: the resolution after which an episode is not upgraded any more (0: never upgrade). */
    var seriesCutoff: Int
        get() = prefs.getInt("series_cutoff", 1080)
        set(v) = prefs.edit().putInt("series_cutoff", v).apply()

    /** Monitored series: releases with fewer seeders than this are skipped. */
    var seriesMinSeeders: Int
        get() = prefs.getInt("series_min_seeders", 1)
        set(v) = prefs.edit().putInt("series_min_seeders", v).apply()

    /** Monitored series: replace an episode below the cutoff when a better release appears. */
    var seriesUpgrade: Boolean
        get() = prefs.getBoolean("series_upgrade", true)
        set(v) = prefs.edit().putBoolean("series_upgrade", v).apply()

    /** Monitored series: a download that moved nothing for this many hours failed. */
    var seriesStallHours: Int
        get() = prefs.getInt("series_stall_hours", 6)
        set(v) = prefs.edit().putInt("series_stall_hours", v).apply()

    /** "auto" (qBittorrent if installed, else aria2), "qbittorrent" or "aria2". */
    var torrentClient: String
        get() = prefs.getString("torrent_client", "auto")!!
        set(v) = prefs.edit().putString("torrent_client", v).apply()

    /** Set while an app update installs, so the server comes back afterwards. */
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


    /** DNS servers for Alpine and apps, comma-separated; empty uses the network's (see [DnsConfig]). */
    var appsDns: String
        get() = prefs.getString("apps_dns", "")!!
        set(v) = prefs.edit().putString("apps_dns", v).apply()

    companion object {
        /** Ports an app may listen on, minus the one Aurel itself uses. */
        fun validPort(port: Int) = port in 1024..65535 && port != LibraryAddon.PORT
    }
}
