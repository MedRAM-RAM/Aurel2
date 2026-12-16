package com.aurel.home

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.LinearLayout

/** Trakt: the Client ID of the user's own Trakt application, sign-in, and what Aurel does with the account. */
class TraktActivity : MobileActivity() {
    private lateinit var cfg: Config
    private lateinit var body: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cfg = Config(this)
        body = design.page(null, getString(R.string.trakt_title), back = true)
        if (savedInstanceState == null) design.enter(body)
        draw()
    }

    override fun onResume() {
        super.onResume()
        if (::body.isInitialized) draw()
    }

    private fun draw() {
        body.removeAllViews()
        val trakt = Trakt(cfg)
        body.addView(design.text(getString(R.string.trakt_intro), TypeStyle.BodyMedium, design.p.onSurfaceVariant))

        val account = design.group(body, getString(R.string.trakt_account))
        account.item(design.listRow(Icon.Key, getString(R.string.trakt_client_id), getString(R.string.trakt_client_id_body),
            value = cfg.traktClientId.ifEmpty { getString(R.string.trakt_not_set) }) { editClientId() }.view)
        account.item(design.listRow(Icon.Link, getString(R.string.trakt_redirect), getString(R.string.trakt_redirect_body), Trailing.None, value = TraktCore.REDIRECT) {
            design.copy(getString(R.string.trakt_redirect), TraktCore.REDIRECT)
        }.view)
        account.item(design.listRow(Icon.Globe, getString(R.string.trakt_new_app), null, Trailing.External) {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://trakt.tv/oauth/applications/new")))
        }.view)

        if (trakt.connected) {
            body.addView(design.banner(Tone.Success, Icon.Check, getString(R.string.trakt_connected, cfg.traktUser.ifEmpty { "Trakt" })).view, design.lp(top = Space.LG))
            body.addView(design.button(getString(R.string.trakt_disconnect), ButtonKind.Outlined, Icon.Close) {
                design.confirm(getString(R.string.trakt_disconnect), getString(R.string.trakt_disconnect_body), getString(R.string.trakt_disconnect), destructive = true) {
                    trakt.disconnect(); draw()
                }
            }, design.lp(top = Space.LG))
        } else if (trakt.hasClientId) {
            body.addView(design.button(getString(R.string.trakt_connect), ButtonKind.Filled, Icon.Link, large = true) { connect(trakt) }, design.lp(top = Space.LG))
            body.addView(design.button(getString(R.string.trakt_paste), ButtonKind.Text, Icon.Paste) { paste(trakt) }, design.lp(top = Space.SM))
        }

        val discover = design.group(body, getString(R.string.trakt_discover))
        discover.item(design.switchRow(Icon.Sparkle, getString(R.string.trakt_shelves), getString(R.string.trakt_shelves_body), cfg.traktShelves) { cfg.traktShelves = it }.view)

        val download = design.group(body, getString(R.string.trakt_download))
        download.item(design.switchRow(Icon.Download, getString(R.string.trakt_auto), getString(R.string.trakt_auto_body), cfg.traktAuto) { on ->
            if (on && !trakt.connected) { design.snackbar(getString(R.string.trakt_connect_first)); draw(); return@switchRow }
            cfg.traktAuto = on
            if (on) background({ trakt.ensureDownloadList() }) { r ->
                r.onFailure { design.snackbar(it.text(), long = true) }
                r.onSuccess { design.snackbar(getString(R.string.trakt_list_ready)) }
            }
        }.view)

        val watch = design.group(body, getString(R.string.trakt_watch))
        watch.item(design.switchRow(Icon.Eye, getString(R.string.trakt_scrobble), getString(R.string.trakt_scrobble_body), cfg.traktScrobble) { cfg.traktScrobble = it }.view)
        val access = Scrobbler.hasAccess(this)
        watch.item(design.listRow(Icon.Bell, getString(R.string.trakt_access), getString(R.string.trakt_access_body), Trailing.External,
            value = getString(if (access) R.string.trakt_access_on else R.string.trakt_access_off)) {
            runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        }.view)
    }

    private fun editClientId() {
        val s = design.sheet(getString(R.string.trakt_client_id), getString(R.string.trakt_client_id_sheet))
        val field = design.field(s.body, getString(R.string.trakt_client_id), cfg.traktClientId, mono = true)
        s.actions(getString(R.string.common_save)) {
            val v = field.value.trim()
            if (v != cfg.traktClientId) { Trakt(cfg).disconnect(); cfg.traktClientId = v }
            draw(); true
        }
        s.show()
    }

    private fun connect(trakt: Trakt) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(trakt.authorizeUrl(TraktCore.REDIRECT)))) }
        catch (e: Exception) { design.snackbar(e.text(), long = true) }
    }

    /** For a phone whose browser cannot hand the address back: Trakt shows a code on its page. */
    private fun paste(trakt: Trakt) {
        val url = try { trakt.authorizeUrl(TraktCore.REDIRECT_OOB) } catch (e: Exception) { return design.snackbar(e.text(), long = true) }
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        val s = design.sheet(getString(R.string.trakt_paste), getString(R.string.trakt_paste_body))
        val field = design.field(s.body, getString(R.string.trakt_code), "", mono = true)
        s.actions(getString(R.string.trakt_connect)) {
            val code = field.value
            background({ trakt.finishFromPaste(code) }) { r ->
                val err = r.getOrNull()
                if (r.isSuccess && err == null) { design.snackbar(getString(R.string.trakt_connected_short)); draw() } else design.snackbar(err ?: r.exceptionOrNull()?.text().orEmpty(), long = true)
            }
            true
        }
        s.show()
    }
}

/** Receives aurel://trakt?code=… after the user allowed the app on Trakt, finishes the sign-in and goes back to the Trakt screen. */
class TraktCallbackActivity : android.app.Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent?.data
        val app = applicationContext
        Thread({
            val err = Trakt(Config(app)).finishFromRedirect(uri)
            runOnUiThread {
                android.widget.Toast.makeText(app, err ?: app.getString(R.string.trakt_connected_short), android.widget.Toast.LENGTH_LONG).show()
                startActivity(Intent(app, TraktActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
                finish()
            }
        }, "trakt-signin").start()
    }
}
