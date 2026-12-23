package com.aurel.home

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.LinearLayout
import java.io.File
import java.util.Locale

/**
 * The media settings, one page per subject ([intent]): the library and its folders, quality and the automatic
 * search, downloads, subtitles, and watching on other devices. A setting is in one place only and applies at once.
 */
class MediaSettingsActivity : MobileActivity() {
    private lateinit var cfg: Config
    private lateinit var content: LinearLayout
    private val p get() = design.p
    private val section by lazy { intent.getStringExtra("section") ?: LIBRARY }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cfg = Config(this)
        val page = design.page(null, getString(titleOf(section)), back = true)
        content = design.column(); page.addView(content)
        draw()
        if (savedInstanceState == null) design.enter(page)
    }

    override fun onResumeUnlocked() { applyPendingFolder(); draw() }

    private fun draw() {
        content.removeAllViews()
        when (section) {
            QUALITY -> drawQuality()
            DOWNLOADS -> drawDownloads()
            SUBTITLES -> drawSubtitles()
            DEVICES -> { drawJellyfin(); drawAddon() }
            else -> drawLibrary()
        }
    }

    // --- rows ---------------------------------------------------------------------------------------

    private fun MobileUi.GroupLayout.switch(icon: Icon, title: Int, body: Int, on: Boolean, set: (Boolean) -> Unit) =
        item(design.switchRow(icon, getString(title), getString(body), on, set).row.view)

    private fun <T> MobileUi.GroupLayout.pick(icon: Icon, title: Int, body: Int?, options: List<Pair<T, String>>, now: T, details: List<Int>? = null, set: (T) -> Unit) {
        val at = options.indexOfFirst { it.first == now }
        item(design.listRow(icon, getString(title), body?.let(::getString), value = options.getOrNull(at)?.second ?: now.toString()) {
            design.choose(getString(title), options.mapIndexed { i, o -> o.second to details?.get(i)?.let(::getString) }, at) { i -> set(options[i].first); draw() }
        }.view)
    }

    private fun MobileUi.GroupLayout.words(icon: Icon, title: Int, body: Int, hint: String, now: String, set: (String) -> Unit) =
        item(design.listRow(icon, getString(title), now.ifEmpty { getString(body) }) {
            val s = design.sheet(getString(title), getString(body))
            val f = design.field(s.body, getString(R.string.set_words), now, hint = hint)
            s.actions(getString(R.string.common_save)) { set(StremioCore.Taste.parse(f.value).joinToString(", ")); draw(); true }
            s.show()
        }.view)

    private fun MobileUi.GroupLayout.gigabytes(title: Int, now: Int, set: (Int) -> Unit) =
        item(design.listRow(Icon.Storage, getString(title), null, value = gb(now)) {
            val s = design.sheet(getString(title), getString(R.string.lib_max_size_sheet))
            val f = design.field(s.body, getString(R.string.lib_gb), now.toString(), numeric = true)
            s.actions(getString(R.string.common_save)) {
                val v = f.value.trim().toIntOrNull()
                if (v == null || v !in 0..500) { f.error(getString(R.string.lib_size_error)); return@actions false }
                set(v); draw(); true
            }
            s.show()
        }.view)

    private fun gb(n: Int) = if (n == 0) getString(R.string.lib_no_limit) else "$n GB"
    private fun resolutions(none: Int) = listOf(2160 to "4K", 1080 to "1080p", 720 to "720p", 480 to "480p", 0 to getString(none))

    // --- quality and search ----------------------------------------------------------------------

    private fun drawQuality() {
        val limits = design.group(content, getString(R.string.set_limits), getString(R.string.set_limits_body))
        limits.pick(Icon.Video, R.string.lib_quality, null, resolutions(R.string.lib_no_limit), cfg.streamMaxResolution) { cfg.streamMaxResolution = it }
        limits.gigabytes(R.string.set_max_movie, cfg.streamMaxSizeGb) { cfg.streamMaxSizeGb = it }
        limits.gigabytes(R.string.set_max_episode, cfg.episodeMaxSizeGb) { cfg.episodeMaxSizeGb = it }
        limits.item(design.listRow(Icon.Sparkle, getString(R.string.lib_suggest), getString(R.string.lib_suggest_body), Trailing.None) { suggest() }.view)

        val taste = design.group(content, getString(R.string.set_taste))
        taste.pick(Icon.Memory, R.string.set_codec, null, listOf("any" to getString(R.string.set_codec_any), "hevc" to getString(R.string.set_codec_hevc), "avc" to getString(R.string.set_codec_avc)), cfg.releaseCodec,
            listOf(R.string.set_codec_any_body, R.string.set_codec_hevc_body, R.string.set_codec_avc_body)) { cfg.releaseCodec = it }
        taste.switch(Icon.Contrast, R.string.set_no_hdr, R.string.set_no_hdr_body, cfg.releaseNoHdr) { cfg.releaseNoHdr = it }
        taste.switch(Icon.Headphones, R.string.set_original, R.string.set_original_body, cfg.releaseOriginal) { cfg.releaseOriginal = it }
        taste.words(Icon.Star, R.string.set_preferred, R.string.set_preferred_body, "remux, atmos", cfg.releasePreferred) { cfg.releasePreferred = it }
        taste.words(Icon.Stop, R.string.set_blocked, R.string.set_blocked_body, "3d, hindi", cfg.releaseBlocked) { cfg.releaseBlocked = it }

        val auto = design.group(content, getString(R.string.series_set_title), getString(R.string.series_set_body))
        auto.switch(Icon.Search, R.string.series_set_auto, R.string.series_set_auto_body, cfg.seriesAuto) { cfg.seriesAuto = it }
        auto.switch(Icon.Refresh, R.string.series_set_upgrade, R.string.series_set_upgrade_body, cfg.seriesUpgrade) { cfg.seriesUpgrade = it; draw() }
        if (cfg.seriesUpgrade) auto.pick(Icon.Video, R.string.series_set_cutoff, R.string.series_set_cutoff_body, resolutions(R.string.series_never), cfg.seriesCutoff) { cfg.seriesCutoff = it }
        auto.pick(Icon.Network, R.string.series_set_seeders, R.string.series_set_seeders_body, listOf(1, 2, 5, 10, 25).map { it to "$it" }, cfg.seriesMinSeeders) { cfg.seriesMinSeeders = it }
        auto.switch(Icon.Layers, R.string.series_set_packs, R.string.series_set_packs_body, cfg.seriesPacks) { cfg.seriesPacks = it; draw() }
        if (cfg.seriesPacks) auto.pick(Icon.Network, R.string.series_set_pack_seeders, R.string.series_set_pack_seeders_body, listOf(5, 10, 25, 50, 100).map { it to "$it" }, cfg.seriesPackMinSeeders) { cfg.seriesPackMinSeeders = it }
    }

    /** Suggests a resolution and size limit from the screen and the free space, and applies them if the user agrees. */
    private fun suggest() {
        val m = resources.displayMetrics
        background({ MediaHost.engine(this).freeForDownloads() }) { r ->
            val s = QualityCore.suggest(minOf(m.widthPixels, m.heightPixels), r.getOrDefault(0L))
            design.confirm(getString(R.string.lib_suggest), getString(R.string.lib_suggest_result, if (s.resolution >= 2160) "4K" else "${s.resolution}p", gb(s.maxGb)), getString(R.string.lib_suggest_apply)) {
                cfg.streamMaxResolution = s.resolution; cfg.streamMaxSizeGb = s.maxGb; draw()
            }
        }
    }

    // --- downloads ----------------------------------------------------------------------------------

    private fun drawDownloads() {
        val wait = design.group(content, getString(R.string.set_wait), getString(R.string.set_wait_body))
        wait.switch(Icon.Wifi, R.string.set_wifi, R.string.set_wifi_body, cfg.downloadsWifiOnly) { cfg.downloadsWifiOnly = it }
        wait.pick(Icon.Battery, R.string.set_battery, R.string.set_battery_body, listOf(0 to getString(R.string.lib_off)) + listOf(15, 20, 30, 50).map { it to "$it%" }, cfg.downloadsMinBattery) { cfg.downloadsMinBattery = it }
        wait.switch(Icon.Thermometer, R.string.set_heat, R.string.set_heat_body, cfg.downloadsPauseHot) { cfg.downloadsPauseHot = it }

        val torrents = design.group(content, getString(R.string.set_torrents))
        torrents.pick(Icon.Download, R.string.lib_client, null, listOf("auto" to getString(R.string.lib_client_auto), "qbittorrent" to "qBittorrent", "aria2" to "aria2"), cfg.torrentClient) { cfg.torrentClient = it }
        torrents.switch(Icon.Network, R.string.lib_trackers_auto, R.string.lib_trackers_auto_body, cfg.trackersAuto) { cfg.trackersAuto = it }
        torrents.pick(Icon.Clock, R.string.series_set_stall, R.string.series_set_stall_body, listOf(2, 6, 12, 24, 48).map { it to getString(R.string.series_hours, it) }, cfg.seriesStallHours) { cfg.seriesStallHours = it }
        // Moving a file already takes its torrent away.
        if (cfg.organizeMethod == "link") torrents.switch(Icon.Trash, R.string.lib_remove_finished, R.string.lib_remove_finished_body, cfg.removeFinished) { cfg.removeFinished = it }
        val more = design.group(content)
        (more.layoutParams as LinearLayout.LayoutParams).topMargin = design.dp(Space.SM)
        more.switch(Icon.Bell, R.string.lib_notices, R.string.lib_notices_body, cfg.mediaNotices) { cfg.mediaNotices = it }
    }

    // --- subtitles ------------------------------------------------------------------------------------

    private fun drawSubtitles() {
        val chosen = cfg.subtitleLangs.split(',').filter { it.isNotEmpty() }
        val g = design.group(content, getString(R.string.lib_subtitles), getString(R.string.lib_subtitles_sheet))
        val here = resources.configuration.locales[0]
        fun name(two: String) = Locale.forLanguageTag(two).getDisplayLanguage(here).replaceFirstChar { it.titlecase(here) }
        val all = OrganizerCore.languages.map { (code, two) -> code to name(two) }.sortedWith(compareBy({ it.first !in chosen }, { it.second }))
        for ((code, label) in all) g.item(design.switchRow(null, label, null, code in chosen) { on ->
            val now = cfg.subtitleLangs.split(',').filter { it.isNotEmpty() && it != code }
            cfg.subtitleLangs = (if (on) now + code else now).joinToString(",")
        }.row.view)
    }

    // --- the library and its folders ------------------------------------------------------------------

    private fun drawLibrary() {
        val g = design.group(content, getString(R.string.lib_organizer))
        g.pick(Icon.Link, R.string.lib_method, null, listOf("move" to getString(R.string.lib_method_move), "link" to getString(R.string.lib_method_link)), cfg.organizeMethod,
            listOf(R.string.lib_method_move_body, R.string.lib_method_link_body)) { cfg.organizeMethod = it }
        g.switch(Icon.Refresh, R.string.lib_auto, R.string.lib_auto_body, cfg.organizeAuto) { cfg.organizeAuto = it }
        g.switch(Icon.Search, R.string.lib_lookup, R.string.lib_lookup_body, cfg.organizeLookup) { cfg.organizeLookup = it }
        g.item(design.listRow(Icon.Key, getString(R.string.lib_tmdb), getString(R.string.lib_tmdb_body), value = getString(if (cfg.tmdbKey.isBlank()) R.string.lib_off else R.string.lib_tmdb_on)) { tmdbSheet() }.view)
        val f = design.group(content, getString(R.string.lib_folders), getString(R.string.lib_folders_body))
        for (k in MediaFolders.Kind.values())
            f.item(design.listRow(if (k == MediaFolders.Kind.DL_MOVIES || k == MediaFolders.Kind.DL_SHOWS) Icon.Download else Icon.Folder, folderTitle(k), folders.current(k).path) { chooseFolder(k) }.view)
    }

    // A folder picked before file access was granted, applied once it is.
    private var pendingFolder: Pair<MediaFolders.Kind, File>? = null
    private val folders by lazy { MediaFolders(this, cfg, Alpine(this, Paths(this))) }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        if (requestCode == Storage.REQUEST_CODE) applyPendingFolder()
    }

    private fun applyPendingFolder() {
        val (k, dir) = pendingFolder ?: return
        if (!Storage.hasAccess(this)) return
        pendingFolder = null
        setFolder(k, dir)
    }

    private fun folderTitle(k: MediaFolders.Kind) = getString(when (k) {
        MediaFolders.Kind.DL_MOVIES -> R.string.lib_folder_dl_movies; MediaFolders.Kind.DL_SHOWS -> R.string.lib_folder_dl_shows
        MediaFolders.Kind.MOVIES -> R.string.lib_folder_movies; MediaFolders.Kind.SHOWS -> R.string.lib_folder_shows
    })

    private fun chooseFolder(k: MediaFolders.Kind) {
        val volumes = Storage.volumes(this)
        val def = folders.default(k)
        val dirs = listOf(def) + volumes.map { v -> if (v.appDirOnly) File(v.appDir, "${MediaFoldersCore.BASE}/${k.sub}") else MediaFoldersCore.onVolume(v.root, k.sub) }
        val options = listOf(getString(R.string.lib_folder_default) to def.path) + volumes.mapIndexed { i, v ->
            v.label to dirs[i + 1].path + " · " + sizeText(v.free) + if (v.appDirOnly) " · " + getString(R.string.lib_folder_app_only) else ""
        }
        val current = folders.current(k).path
        design.choose(folderTitle(k), options, dirs.indexOfFirst { it.path == current }, getString(R.string.lib_folder_note)) { i ->
            val dir = dirs[i]
            val needs = getExternalFilesDirs(null).filterNotNull().none { dir.path.startsWith(it.path) }
            if (!needs || Storage.hasAccess(this)) setFolder(k, if (i == 0) null else dir)
            else { pendingFolder = k to dir; design.snackbar(getString(R.string.lib_folder_access, dir.path), long = true); Storage.requestAccess(this) }
        }
    }

    /** [dir] null: back to the default. */
    private fun setFolder(k: MediaFolders.Kind, dir: File?) {
        val target = dir ?: folders.default(k)
        if (!target.isDirectory && !target.mkdirs()) { design.snackbar(getString(R.string.lib_folder_cant, target.path), long = true); return }
        val before = cfg.mediaFolder(k.key)
        cfg.setMediaFolder(k.key, dir?.path)
        if (folders.dirs().conflict() != null) {
            cfg.setMediaFolder(k.key, before)
            design.snackbar(getString(R.string.lib_folder_clash), long = true); return
        }
        if (ServerService.running) ServerService.restart(this)
        design.snackbar(getString(R.string.lib_folder_set, target.path), long = true)
        draw()
    }

    private fun tmdbSheet() {
        val s = design.sheet(getString(R.string.lib_tmdb), getString(R.string.lib_tmdb_sheet))
        val f = design.field(s.body, getString(R.string.lib_tmdb_key), cfg.tmdbKey, secret = true, mono = true)
        s.actions(getString(R.string.common_save)) {
            val key = f.value.trim()
            cfg.tmdbKey = key
            draw()
            if (key.isNotEmpty()) background({ Tmdb.test(key) }) { r ->
                r.onSuccess { design.snackbar(getString(R.string.lib_tmdb_works, it)) }
                r.onFailure { design.snackbar(getString(R.string.lib_tmdb_failed, it.message ?: it.javaClass.simpleName), long = true) }
            }
            true
        }
        s.show()
    }

    // --- watching on other devices -------------------------------------------------------------------

    /** The address to type in the Jellyfin app of a TV or another phone. */
    private fun drawJellyfin() {
        val apps = Apps(this, Paths(this)); val app = apps.catalog.first { it.id == "jellyfin" }
        val g = design.group(content, "Jellyfin", getString(R.string.dev_jellyfin_body))
        if (!apps.isInstalled(app)) {
            g.item(design.listRow(Icon.Apps, getString(R.string.dev_jellyfin_install), null) { startActivity(Intent(this, AppsActivity::class.java)) }.view)
            return
        }
        val url = Device.localIps().firstOrNull()?.let { "http://$it:${app.port}" }
        g.item(design.listRow(Icon.Copy, url ?: getString(R.string.home_connect_wifi), getString(R.string.dev_jellyfin_copy), Trailing.None) { url?.let { design.copy("Jellyfin", it) } }.view)
        if (!ServerService.running) g.item(design.listRow(Icon.Server, getString(R.string.lib_server_off), getString(R.string.dev_server_off), Trailing.None).view)
        g.item(design.listRow(Icon.OpenExternal, getString(R.string.dev_jellyfin_open), null, Trailing.External) {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("http://127.0.0.1:${app.port}"))) }
        }.view)
    }

    private fun drawAddon() {
        val g = design.group(content, getString(R.string.lib_stremio), getString(R.string.lib_stremio_body))
        g.item(design.switchRow(Icon.Play, getString(R.string.lib_stremio_on), null, cfg.libraryAddon) { on ->
            cfg.libraryAddon = on
            val host = MediaHost.instance
            if (host != null) { if (on) host.startLibraryAddon()?.let { design.snackbar(it) } else host.stopLibraryAddon() }
            draw()
        }.row.view)
        if (!cfg.libraryAddon) return
        val ip = Device.localIps().firstOrNull()
        val url = ip?.let { "http://$it:${LibraryAddon.PORT}/${cfg.libraryAddonKey}/manifest.json" }
        g.item(design.listRow(Icon.Copy, getString(R.string.lib_stremio_copy), url?.let { getString(R.string.lib_stremio_copy_body) } ?: getString(R.string.home_connect_wifi), Trailing.None) {
            url?.let { design.copy(getString(R.string.lib_stremio_address), it, sensitive = true) }
        }.view)
        if (url != null) g.item(design.listRow(Icon.OpenExternal, getString(R.string.lib_stremio_open), null, Trailing.External) {
            // Aurel opens such links too, but this one is for the other app.
            startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW, Uri.parse(url.replaceFirst("http:", "stremio:"))), getString(R.string.lib_stremio_open))
                .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(android.content.ComponentName(this, AddonsActivity::class.java))))
        }.view)
        g.item(design.listRow(Icon.Key, getString(R.string.lib_stremio_newkey), getString(R.string.lib_stremio_newkey_body), Trailing.None) {
            design.confirm(getString(R.string.lib_stremio_newkey), getString(R.string.lib_stremio_newkey_body), getString(R.string.lib_stremio_newkey_do)) {
                cfg.libraryAddonKey = cfg.randomKey(); draw()
            }
        }.view)
    }

    companion object {
        const val LIBRARY = "library"; const val QUALITY = "quality"; const val DOWNLOADS = "downloads"; const val SUBTITLES = "subtitles"; const val DEVICES = "devices"

        fun titleOf(section: String) = when (section) {
            QUALITY -> R.string.set_quality; DOWNLOADS -> R.string.nav_downloads; SUBTITLES -> R.string.set_subtitles; DEVICES -> R.string.set_devices; else -> R.string.set_library
        }

        fun intent(ctx: Context, section: String): Intent = Intent(ctx, MediaSettingsActivity::class.java).putExtra("section", section)
    }
}
