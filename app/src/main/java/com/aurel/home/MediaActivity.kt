package com.aurel.home

import android.os.Bundle

/** The media tab: find movies and shows, and the organized library. Both pages live in the control panel. */
class MediaActivity : MobileActivity() {
    private lateinit var cfg: Config

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cfg = Config(this)
        val page = design.page(MediaActivity::class.java, getString(R.string.nav_media))
        design.grid(page, listOf(
            design.actionTile(Icon.Search, getString(R.string.home_discover), getString(R.string.home_discover_body), tone = Tone.Primary) { DashboardActivity.open(this, "discover") },
            design.actionTile(Icon.Video, getString(R.string.home_library), getString(R.string.home_library_body)) { DashboardActivity.open(this, "library") },
        ))
        val addon = design.group(page, getString(R.string.media_stremio))
        addon.item(design.listRow(Icon.Copy, getString(R.string.media_stremio_copy), getString(R.string.media_stremio_copy_body)) {
            val ip = Device.localIps().firstOrNull()
            when {
                !cfg.libraryAddon -> design.snackbar(getString(R.string.media_stremio_off))
                ip == null -> design.snackbar(getString(R.string.home_connect_wifi_share))
                else -> design.copy(getString(R.string.media_stremio), "http://$ip:${LibraryAddon.PORT}/${cfg.libraryAddonKey}/manifest.json", sensitive = true)
            }
        }.view)
        if (savedInstanceState == null) design.enter(page)
    }
}
