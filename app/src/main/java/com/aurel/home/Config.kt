package com.aurel.home

import android.content.Context

/** User settings, persisted in private SharedPreferences. */
class Config(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("config", Context.MODE_PRIVATE)
    /** Tokens and passwords, encrypted with a keystore key (older plaintext values move over on read). */
    private val secrets = SecretStore(prefs)

    /**
     * App language: [LocaleCore.SYSTEM] follows the phone,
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

    /** How the organizer puts a finished download in the library: "move" (the default) or "link" (keeps seeding, no extra space when it can). */
    var organizeMethod: String
        get() = prefs.getString("organize_method", "move")!!.takeIf { it in setOf("link", "move") } ?: "move"
        set(v) = prefs.edit().putString("organize_method", v).apply()

    /** Host folder for other downloads (set by version 1.4.0), or null for AurelMedia/Downloads. */
    val downloadsFolder: String? get() = prefs.getString("downloads_folder", null)

    /**
     * A media folder the user picked ([MediaFolders.Kind] key: dl_movies, dl_shows, movies, shows), or null for its default.
     * 1.4.0's single library folder still counts: its Movies and Shows.
     */
    fun mediaFolder(key: String): String? = prefs.getString("folder.$key", null)
        ?: prefs.getString("library_folder", null)?.let { lib -> when (key) { "movies" -> "$lib/Movies"; "shows" -> "$lib/Shows"; else -> null } }

    fun setMediaFolder(key: String, dir: String?) = prefs.edit().apply {
        if (dir == null) remove("folder.$key") else putString("folder.$key", dir)
    }.apply()

    /** Notifications for downloads and the library ([MediaNotices]). */
    var mediaNotices: Boolean
        get() = prefs.getBoolean("media_notices", true)
        set(v) = prefs.edit().putBoolean("media_notices", v).apply()

    /** The user's TMDB API key (v3) or read access token (v4); empty for Cinemeta only. */
    var tmdbKey: String
        get() = secrets.get("tmdb_key").orEmpty()
        set(v) = secrets.put("tmdb_key", v.trim())

    /** Refresh the public tracker list weekly from a well-known list on GitHub. */
    var trackersAuto: Boolean
        get() = prefs.getBoolean("trackers_auto", true)
        set(v) = prefs.edit().putBoolean("trackers_auto", v).apply()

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

    /** The settings a backup may save (see [BackupCore]). */
    fun backupValues(): Map<String, Any?> = prefs.all

    fun restore(values: Map<String, Any>) {
        val e = prefs.edit()
        for ((k, v) in values) when (v) {
            is Boolean -> e.putBoolean(k, v)
            is Int -> e.putInt(k, v)
            is String -> e.putString(k, v)
        }
        e.apply()
    }

    fun secret(name: String): String = secrets.get(name).orEmpty()
    fun putSecret(name: String, value: String) { if (value.isEmpty()) secrets.remove(name) else secrets.put(name, value) }

    /** Client ID of the user's own Trakt application; empty when Trakt is not set up. */
    var traktClientId: String
        get() = prefs.getString("trakt_client_id", "")!!
        set(v) = prefs.edit().putString("trakt_client_id", v.trim()).apply()

    var traktUser: String
        get() = prefs.getString("trakt_user", "")!!
        set(v) = prefs.edit().putString("trakt_user", v).apply()

    /** Epoch milliseconds when the Trakt access token expires. */
    var traktExpires: Long
        get() = prefs.getLong("trakt_expires", 0)
        set(v) = prefs.edit().putLong("trakt_expires", v).apply()

    /** PKCE verifier, state and redirect of a sign-in that is under way. */
    var traktPending: String
        get() = prefs.getString("trakt_pending", "")!!
        set(v) = prefs.edit().putString("trakt_pending", v).apply()

    /** Trending, Coming soon and Recommended rows in Discover. */
    var traktShelves: Boolean
        get() = prefs.getBoolean("trakt_shelves", true)
        set(v) = prefs.edit().putBoolean("trakt_shelves", v).apply()

    /** Download what is added to the private Trakt list called "Download". */
    var traktAuto: Boolean
        get() = prefs.getBoolean("trakt_auto", false)
        set(v) = prefs.edit().putBoolean("trakt_auto", v).apply()

    var traktListSlug: String
        get() = prefs.getString("trakt_list_slug", "")!!
        set(v) = prefs.edit().putString("trakt_list_slug", v).apply()

    /** IMDb ids of Download-list titles already handed to the trackers (a JSON array). */
    var traktHandled: String
        get() = prefs.getString("trakt_handled", "[]")!!
        set(v) = prefs.edit().putString("trakt_handled", v).apply()

    /** Tell Trakt about films and episodes watched in other players on this phone. */
    var traktScrobble: Boolean
        get() = prefs.getBoolean("trakt_scrobble", true)
        set(v) = prefs.edit().putBoolean("trakt_scrobble", v).apply()

    /** Recent Discover searches, newest first (see [DiscoverCore.remember]). */
    var searchHistory: List<String>
        get() = DiscoverCore.historyFromJson(prefs.getString("search_history", null))
        set(v) = prefs.edit().putString("search_history", DiscoverCore.historyToJson(v)).apply()

    /** Titles saved for later without downloading them. */
    var watchLater: List<StremioCore.MetaPreview>
        get() = DiscoverCore.watchLaterFromJson(prefs.getString("watch_later", null))
        set(v) = prefs.edit().putString("watch_later", DiscoverCore.watchLaterToJson(v)).apply()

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

    /** The largest episode picked on its own, in GB (0: no limit); until it is set, the limit for movies counts. */
    var episodeMaxSizeGb: Int
        get() = prefs.getInt("episode_max_gb", streamMaxSizeGb)
        set(v) = prefs.edit().putInt("episode_max_gb", v).apply()

    /** Words that rule a release out, and words that put it first, comma-separated (see [StremioCore.Taste]). */
    var releaseBlocked: String
        get() = prefs.getString("release_blocked", "")!!
        set(v) = prefs.edit().putString("release_blocked", v).apply()

    var releasePreferred: String
        get() = prefs.getString("release_preferred", "")!!
        set(v) = prefs.edit().putString("release_preferred", v).apply()

    /** "any", "hevc" (first when there is one) or "avc" (never HEVC or AV1). */
    var releaseCodec: String
        get() = prefs.getString("release_codec", "any")!!.takeIf { it in setOf("any", "hevc", "avc") } ?: "any"
        set(v) = prefs.edit().putString("release_codec", v).apply()

    var releaseNoHdr: Boolean
        get() = prefs.getBoolean("release_no_hdr", false)
        set(v) = prefs.edit().putBoolean("release_no_hdr", v).apply()

    /** Skip releases that name a dubbing language and don't carry the original one. */
    var releaseOriginal: Boolean
        get() = prefs.getBoolean("release_original", false)
        set(v) = prefs.edit().putBoolean("release_original", v).apply()

    /** Downloads wait while the phone is on a metered network. */
    var downloadsWifiOnly: Boolean
        get() = prefs.getBoolean("downloads_wifi_only", false)
        set(v) = prefs.edit().putBoolean("downloads_wifi_only", v).apply()

    /** Downloads wait below this battery level while the phone is not charging (0: never). */
    var downloadsMinBattery: Int
        get() = prefs.getInt("downloads_min_battery", 0)
        set(v) = prefs.edit().putInt("downloads_min_battery", v).apply()

    /** How the Library is sorted: "added", "name" or "year". */
    var librarySort: String
        get() = prefs.getString("library_sort", "added")!!
        set(v) = prefs.edit().putString("library_sort", v).apply()

    /** Downloads wait while the battery is too hot. */
    var downloadsPauseHot: Boolean
        get() = prefs.getBoolean("downloads_pause_hot", true)
        set(v) = prefs.edit().putBoolean("downloads_pause_hot", v).apply()

    /** Download new versions of Aurel in the background: "off", "wifi" (unmetered networks only) or "any". Installing still asks you. */
    var autoUpdate: String
        get() = prefs.getString("auto_update", "wifi")!!.takeIf { it in setOf("off", "wifi", "any") } ?: "wifi"
        set(v) = prefs.edit().putString("auto_update", v).apply()

    /** The version the "update ready" notification was last shown for, so it is shown once. */
    var updateNotified: String
        get() = prefs.getString("update_notified", "")!!
        set(v) = prefs.edit().putString("update_notified", v).apply()

    /** Monitored movies and shows: search for what is wanted and download it on its own. */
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

    /** Monitored titles: the resolution after which a file is not upgraded any more (0: never upgrade). */
    var seriesCutoff: Int
        get() = prefs.getInt("series_cutoff", 1080)
        set(v) = prefs.edit().putInt("series_cutoff", v).apply()

    /** Monitored titles: releases with fewer seeders than this are skipped. */
    var seriesMinSeeders: Int
        get() = prefs.getInt("series_min_seeders", 1)
        set(v) = prefs.edit().putInt("series_min_seeders", v).apply()

    /** Monitored titles: replace a file below the cutoff when a better release appears. */
    var seriesUpgrade: Boolean
        get() = prefs.getBoolean("series_upgrade", true)
        set(v) = prefs.edit().putBoolean("series_upgrade", v).apply()

    /** Monitored titles: a download that moved nothing for this many hours failed. */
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
}
