package com.aurel.home

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import org.json.JSONObject
import java.security.MessageDigest

/**
 * The web dashboard: a single-page UI (assets/dashboard.html) plus a JSON API to manage
 * modules and apps, Discover (Stremio addons) and the library organizer. Runs inside [ServerService], beside the supervisor, so
 * restarting services doesn't take it down.
 *
 * Auth: log in with the dashboard password (shown in the app) for a session cookie, or send
 * it as "Authorization: Bearer <password>" from scripts.
 */
class Dashboard(private val ctx: Context) {
    private val cfg = Config(ctx)
    private val paths = Paths(ctx)
    private val apps = Apps(ctx, paths)
    private val alpine = Alpine(ctx, paths)
    private val files = FileBrowser(ctx, paths)
    private val auth = AuthSecurity(cfg.dashboardAuth, persist = { cfg.dashboardAuth = it })
    // Downloads and log views hold a thread each.
    private val http = Http(cfg.dashboardPort, threads = 16, handler = ::handle)
    /** Discover (Stremio addons) and the library organizer. */
    private val engine = MediaEngine(ctx, paths, apps, alpine)
    private val libraryAddon = LibraryAddon({ cfg.libraryAddonKey }, engine::mediaRoot)
    private val uiPrefs = UiPrefs(java.io.File(paths.root, "ui-prefs.json"))

    fun start() {
        http.start()
        phoneInstance = this
        engine.start()
        if (cfg.libraryAddon) startLibraryAddon()
    }

    fun stop() {
        if (phoneInstance === this) phoneInstance = null
        libraryAddon.stop()
        engine.stop()
        http.stop()
    }

    private fun handle(r: Request): Response {
        if (r.method == "GET" && (r.path == "/" || r.path == "/index.html")) return page(r)
        if (r.method == "GET" && r.path == "/favicon.svg") {
            val svg = ctx.assets.open("favicon.svg").use { it.readBytes() }
            return Response(200, svg, "image/svg+xml", mapOf("Cache-Control" to "max-age=86400"))
        }
        if (r.method == "GET" && r.path.startsWith("/module-icons/")) {
            return pngAsset("module-icons", r.path.removePrefix("/module-icons/"))
        }
        if (!r.path.startsWith("/api/")) return Response.error(404, "not found")
        if (!AuthSecurity.browserAllowed(r.method, r.headers, false)) {
            return Response.error(403, "Use the dashboard from its own address")
        }
        if (r.path == "/api/login" && r.method == "POST") return login(r)
        authorized(r)?.let { return it }
        return route(r)
    }

    /**
     * The single-page UI, gzipped once and revalidated by ETag: it only changes when the app
     * is updated, so browsers usually get a 304 instead of the page.
     */
    private fun page(r: Request): Response {
        val etag = "\"${ctx.packageManager.getPackageInfo(ctx.packageName, 0).lastUpdateTime}\""
        val headers = SECURITY_HEADERS + mapOf("ETag" to etag, "Cache-Control" to "no-cache", "Vary" to "Accept-Encoding")
        if (r.headers["if-none-match"] == etag) return Response(304, ByteArray(0), "text/html; charset=utf-8", headers)
        val gzip = r.headers["accept-encoding"].orEmpty().contains("gzip")
        return Response(
            200, if (gzip) pageGzip else pageRaw, "text/html; charset=utf-8",
            if (gzip) headers + ("Content-Encoding" to "gzip") else headers,
        )
    }

    /** Bundled module logos change only with the app. */
    private fun pngAsset(directory: String, name: String): Response {
        if (!Regex("[a-z0-9-]+\\.png").matches(name)) return Response.error(404, "not found")
        val bytes = try {
            ctx.assets.open("$directory/$name").use { it.readBytes() }
        } catch (_: java.io.IOException) {
            return Response.error(404, "not found")
        }
        return Response(200, bytes, "image/png", mapOf("Cache-Control" to "max-age=86400"))
    }

    private val pageRaw by lazy { ctx.assets.open("dashboard.html").use { it.readBytes() } }
    private val pageGzip by lazy {
        java.io.ByteArrayOutputStream().also { out -> java.util.zip.GZIPOutputStream(out).use { it.write(pageRaw) } }.toByteArray()
    }

    /** The API itself. */
    private fun route(r: Request): Response {
        val seg = r.path.removePrefix("/api/").split('/')
        return when {
            r.method == "POST" && seg == listOf("logout") -> {
                auth.logout(r.cookie(COOKIE))
                Response.json(JSONObject().put("ok", true), headers = mapOf("Set-Cookie" to "$COOKIE=; Max-Age=0; Path=/; HttpOnly; SameSite=Strict"))
            }
            seg.firstOrNull() == "ui" && seg.getOrNull(1) == "prefs" -> uiPrefs.handle(r, seg.drop(2))
            r.method == "GET" && seg == listOf("status") -> Response.json(status())
            // Everything the overview shows, in one request instead of four.
            r.method == "GET" && seg == listOf("overview") -> Response.json(
                JSONObject().put("status", status()).put("modules", modules()).put("services", servicesJson())
            )
            r.method == "GET" && seg == listOf("settings") -> Response.json(settings())
            r.method == "POST" && seg == listOf("settings") -> saveSettings(r)
            r.method == "GET" && seg == listOf("modules") -> {
                if (r.query["check"] == "1") AppUpdates.maybeCheckAsync(ctx, force = false)
                Response.json(modules())
            }
            r.method == "POST" && seg == listOf("modules", "check-updates") -> checkModuleUpdates()
            r.method == "POST" && seg == listOf("modules", "update-all") -> updateAllModules(r)
            r.method == "GET" && seg.size == 3 && seg[0] == "modules" && seg[2] == "connection" -> moduleConnection(seg[1])
            r.method == "POST" && seg.size == 3 && seg[0] == "modules" -> moduleAction(seg[1], seg[2], r)
            r.method == "GET" && seg.size == 3 && seg[0] == "services" && seg[2] == "logs" -> logs(seg[1])
            r.method == "POST" && seg.size == 3 && seg[0] == "services" && seg[2] == "restart" -> restart(seg[1])
            r.method == "POST" && seg == listOf("server", "restart") -> {
                ServerService.restart(ctx)
                Response.ok()
            }
            r.method == "GET" && seg == listOf("job") -> Response.json(job())
            r.method == "GET" && seg == listOf("services") -> Response.json(servicesJson())
            seg[0] == "files" -> files.handle(r, seg.drop(1).filter { it.isNotEmpty() })
            seg[0] == "discover" || seg[0] == "library" -> engine.handle(r, seg.filter { it.isNotEmpty() })
            r.method == "GET" && seg == listOf("update") -> Response.json(Updater.json(ctx, r.query["refresh"] == "1"))
            r.method == "POST" && seg == listOf("update", "install") ->
                Updater.installLatest(ctx)?.let { Response.error(409, it) } ?: Response.ok()
            r.method == "POST" && seg == listOf("update", "upload") ->
                Updater.installUpload(ctx, r)?.let { Response.error(409, it) }
                    ?: Updater.error?.let { Response.error(400, it) } ?: Response.ok()
            else -> Response.error(404, "no such endpoint")
        }
    }

    // --- auth ---------------------------------------------------------------------------

    private fun login(r: Request): Response = synchronized(auth) {
        val password = r.json().optString("password")
        val result = auth.password(r.client) { passwordMatches(password) }
        if (result.accepted) newSession(r) else authError(result)
    }

    private fun newSession(r: Request): Response {
        val token = auth.newSession()
        return Response.json(
            JSONObject().put("ok", true),
            headers = mapOf("Set-Cookie" to "$COOKIE=$token; Max-Age=${AuthSecurity.SESSION_MS / 1000}; Path=/; HttpOnly; SameSite=Strict" +
                if (AuthSecurity.secureCookie(r.headers)) "; Secure" else ""),
        )
    }

    private fun authorized(r: Request): Response? = synchronized(auth) {
        if (auth.session(r.cookie(COOKIE))) return null
        val bearer = AuthSecurity.bearer(r.headers) ?: return Response.error(401, "log in first")
        val result = auth.password(r.client) { passwordMatches(bearer) }
        if (result.accepted) null else authError(result)
    }

    private fun authError(result: AuthSecurity.Result, status: Int = 401): Response = if (result.retrySeconds > 0) {
        Response.json(JSONObject().put("error", "Too many password attempts. Try again in ${result.retrySeconds} seconds.")
            .put("retryAfter", result.retrySeconds), 429, mapOf("Retry-After" to result.retrySeconds.toString()))
    } else Response.error(status, "Incorrect password")

    private fun passwordMatches(given: String) = cfg.dashboardPassword.let { pw ->
        pw.isNotEmpty() && MessageDigest.isEqual(given.toByteArray(), pw.toByteArray())
    }

    // --- views --------------------------------------------------------------------------

    private fun status(): JSONObject {
        val d = Device(ctx)
        return JSONObject()
            .put("model", d.model)
            .put("android", d.android)
            .put("battery", d.batteryPercent)
            .put("batteryTemp", d.batteryTempC.toDouble())
            .put("charging", d.charging)
            .put("hot", d.hot)
            .put("ramFreeMb", d.ramFreeMb)
            .put("ramTotalMb", d.ramTotalMb)
            .put("storageFreeMb", d.storageFreeMb)
            .put("storageTotalMb", d.storageTotalMb)
            .put("ips", jsonArray(d.ips))
            .put("uptime", d.uptimeS)
            .put("running", ServerService.running)
            .put("version", ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName)
            .put("metrics", Metrics.sample(ctx))
    }

    private fun servicesJson() = jsonArray(
        ServerService.supervisor?.daemons.orEmpty().map { d ->
            JSONObject().put("name", d.spec.name).put("state", d.state.name.lowercase()).put("restarts", d.restarts)
        }
    )

    private fun daemon(name: String) = ServerService.supervisor?.daemons?.firstOrNull { it.spec.name == name }

    private fun serviceJson(o: JSONObject, name: String): JSONObject {
        val d = daemon(name) ?: return o.put("state", "stopped")
        return o.put("state", d.state.name.lowercase()).put("restarts", d.restarts)
    }

    /** Aggregate state of an app's processes: the least healthy one wins. */
    private fun appState(o: JSONObject, a: AppDef): JSONObject {
        val ds = a.serviceNames.map(::daemon)
        if (ds.any { it == null }) return o.put("state", "stopped")
        val order = listOf("running", "starting", "stopped", "backoff")
        val worst = ds.filterNotNull().maxByOrNull { order.indexOf(it.state.name.lowercase()) }!!
        return o.put("state", worst.state.name.lowercase()).put("restarts", ds.sumOf { it!!.restarts })
    }

    /** Every module the user can add or remove: built-ins and catalog apps. */
    private fun modules(): JSONObject {
        val core = org.json.JSONArray()
        val catalog = jsonArray(apps.catalog.map { a ->
            val installed = apps.isInstalled(a)
            val o = JSONObject()
                .put("id", a.id)
                .put("name", a.name)
                .put("description", a.description)
                .put("port", a.port)
                .put("openable", a.openable)
                .put("hasConnection", installed && a.connection != null)
                .put("size", a.size)
                .put("kind", "app")
                .put("installed", installed)
                .put("enabled", !cfg.isDisabled(a.id))
                .put("storageLabel", a.storageLabel ?: JSONObject.NULL)
                .put("storageDir", cfg.storageDir(a) ?: JSONObject.NULL)
                .put("sharedWith", jsonArray(apps.sharing(a).map { it.name }))
            if (installed) {
                AppUpdates.statusFor(ctx, apps, alpine, a)?.let { o.put("update", it.toJson()) }
            }
            a.serviceNames.mapNotNull(::daemon).lastOrNull()?.let { d ->
                a.noticePattern?.let { p ->
                    d.log.tail(400).asReversed().firstNotNullOfOrNull { l -> p.find(l) }?.let { m ->
                        o.put("notice", a.noticeText.orEmpty().replace("$1", m.groupValues.getOrElse(1) { "" }))
                    }
                }
            }
            o.put("services", jsonArray(a.serviceNames))
            appState(o, a)
        })
        core.put(JSONObject().put("id", "stremio").put("name", "Stremio library addon")
            .put("description", "Your organized movies and shows in Stremio on the home network, played straight from this phone. Install it in Stremio from the address below; it carries a secret key.")
            .put("port", LibraryAddon.PORT).put("kind", "core").put("installed", true).put("enabled", cfg.libraryAddon)
            .put("state", if (libraryAddon.running) "running" else "stopped")
            .put("notice", engine.addonUrl()?.let { "Add to Stremio: $it" } ?: JSONObject.NULL)
            .put("addonUrl", engine.addonUrl() ?: JSONObject.NULL))
        // Typical memory and CPU use, shown on each module card.
        val resources = ModuleResources.all(ctx)
        for (list in listOf(core, catalog)) for (i in 0 until list.length()) {
            val m = list.getJSONObject(i)
            resources[m.getString("id")]?.let { m.put("resources", it.json()) }
        }
        return JSONObject().put("core", core).put("apps", catalog).put("job", job())
            .put("updateChecking", AppUpdates.checking)
    }

    private fun job() = JSONObject()
        .put("title", Jobs.title ?: JSONObject.NULL)
        .put("running", Jobs.running)
        .put("error", Jobs.error ?: JSONObject.NULL)
        .put("log", jsonArray(Jobs.log.tail(200)))

    private fun logs(name: String): Response {
        if (name == "organizer") return Response.json(JSONObject().put("name", name).put("lines", jsonArray(engine.organizer.log.tail(200))))
        val d = daemon(name) ?: return Response.error(404, "$name is not running")
        return Response.json(JSONObject().put("name", name).put("lines", jsonArray(d.log.tail(200))))
    }

    // --- actions ------------------------------------------------------------------------

    private fun restart(name: String): Response {
        val d = daemon(name) ?: return Response.error(404, "$name is not running")
        d.restart()
        return Response.ok()
    }

    private fun checkModuleUpdates(): Response {
        if (Jobs.running) return Response.error(409, "another install is running")
        AppUpdates.maybeCheckAsync(ctx, force = true)
        return Response.json(modules())
    }

    private fun updateAllModules(r: Request): Response {
        if (Jobs.running) return Response.error(409, "another install is running")
        val requested = r.json().optJSONArray("ids")?.let { arr ->
            (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotEmpty() } }.toSet()
        }?.takeIf { it.isNotEmpty() }
        val ids = AppUpdatesCore.selectUpdateAllIds(
            AppUpdates.eligibleApps(ctx, apps, alpine).map { it.id },
            requested,
        )
        if (ids.isEmpty()) return Response.error(409, "No apps have updates available")
        ServerService.updateAll(ctx, ids)
        return Response.json(JSONObject().put("ok", true).put("ids", jsonArray(ids)))
    }

    private fun moduleConnection(id: String): Response {
        val app = apps.catalog.firstOrNull { it.id == id && it.connection != null && apps.isInstalled(it) }
            ?: return Response.error(404, "No module connection details")
        val connection = checkNotNull(app.connection)
        val password = connection.password(alpine.root) ?: return Response.error(404, "Default credentials are unavailable")
        return Response.json(JSONObject().put("port", app.port).put("username", connection.username).put("password", password),
            headers = mapOf("Cache-Control" to "no-store"))
    }

    private fun moduleAction(id: String, action: String, r: Request): Response {
        if (id == "stremio") {
            when (action) {
                "enable" -> { cfg.libraryAddon = true; startLibraryAddon()?.let { return Response.error(409, it) } }
                "disable" -> { cfg.libraryAddon = false; libraryAddon.stop() }
                // A new address: Stremio apps that had the old one lose access.
                "newkey" -> cfg.libraryAddonKey = cfg.randomKey()
                else -> return Response.error(400, "The library addon can be turned on or off, or get a new address")
            }
            return Response.ok()
        }
        val app = apps.catalog.firstOrNull { it.id == id } ?: return Response.error(404, "no module $id")
        if (Jobs.running && action in setOf("install", "update", "remove", "clear")) return Response.error(409, "another install is running")
        when (action) {
            "install" -> ServerService.install(ctx, app)
            "update" -> {
                if (!apps.isInstalled(app)) return Response.error(409, "${app.name} isn't installed")
                ServerService.update(ctx, app)
            }
            "remove" -> r.json().let {
                val library = it.optBoolean("deleteLibrary")
                if (library && !LibraryDeleteCore.confirmed(it.optString(LibraryDeleteCore.FIELD))) return Response.error(400, LibraryDeleteCore.REFUSED)
                ServerService.uninstall(ctx, app, it.optBoolean("deleteData") || library, library)
            }
            "clear" -> {
                if (!apps.isInstalled(app)) return Response.error(409, "${app.name} isn't installed")
                val body = r.json()
                val library = body.optBoolean("deleteLibrary")
                if (library && !LibraryDeleteCore.confirmed(body.optString(LibraryDeleteCore.FIELD))) return Response.error(400, LibraryDeleteCore.REFUSED)
                ServerService.clearData(ctx, app, library)
            }
            "enable", "disable" -> {
                cfg.setDisabled(app.id, action == "disable")
                ServerService.restart(ctx)
            }
            else -> return Response.error(400, "unknown action $action")
        }
        return Response.ok()
    }

    /** Null when it started; otherwise why not (usually the port is taken). */
    private fun startLibraryAddon(): String? = try {
        libraryAddon.start(); null
    } catch (e: java.io.IOException) {
        Jobs.line("Stremio library addon could not start: ${e.message}"); "Port ${LibraryAddon.PORT} is in use"
    }

    private fun settings() = JSONObject().put("autostart", cfg.autostart)
        .put("dashboardPort", cfg.dashboardPort).put("appsDns", cfg.appsDns)

    private fun saveSettings(r: Request): Response = synchronized(auth) {
        val body = r.json()
        val password = body.optString("password")
        if (password.isNotEmpty()) {
            val result = auth.password(r.client) { passwordMatches(body.optString("currentPassword")) }
            if (!result.accepted) return authError(result, 403)
            if (password.length !in 12..128 || password.any { it.isISOControl() }) {
                return Response.error(400, "Use 12–128 characters without control characters")
            }
        }
        if (body.has("autostart") && body.opt("autostart") !is Boolean) return Response.error(400, "Invalid startup preference")
        if (body.has("autostart")) cfg.autostart = body.getBoolean("autostart")
        if (body.has("appsDns")) {
            val dns = DnsConfig.parseCustom(body.optString("appsDns"))
                ?: return Response.error(400, "Enter up to three IP addresses, like 1.1.1.1, 9.9.9.9")
            cfg.appsDns = dns.joinToString(", ")
            Thread({ runCatching { Alpine(ctx, paths).refresh() } }, "dns").start()
        }
        if (password.isNotEmpty()) {
            synchronized(auth) {
                cfg.dashboardPassword = password
                auth.revokeSessions()
                return newSession(r)
            }
        }
        return Response.ok()
    }

    companion object {
        @Volatile private var phoneInstance: Dashboard? = null

        /** Issue a normal session only after our own HTTP listener has started. */
        fun sessionForPhone(): String? {
            val live = phoneInstance ?: return null
            return synchronized(live.auth) {
                if (phoneInstance !== live) null else {
                    val token = live.auth.newSession()
                    "$COOKIE=$token; Max-Age=${AuthSecurity.SESSION_MS / 1000}; Path=/; HttpOnly; SameSite=Strict"
                }
            }
        }

        /** The private, non-exported phone settings screen is already trusted. */
        fun changePasswordFromPhone(ctx: Context, password: String) {
            require(PhoneSettings.validPassword(password)) { "Use 12–128 characters without control characters" }
            val live = phoneInstance
            if (live != null) synchronized(live.auth) {
                live.cfg.dashboardPassword = password
                live.auth.revokeSessions()
            } else {
                val config = Config(ctx)
                config.dashboardPassword = password
                AuthSecurity(config.dashboardAuth, persist = { config.dashboardAuth = it }).revokeSessions()
            }
        }

        private const val COOKIE = "aurel_session"

        private val SECURITY_HEADERS = mapOf(
            "Content-Security-Policy" to "default-src 'self'; img-src 'self' blob: https:; style-src 'self' 'unsafe-inline'; script-src 'self' 'unsafe-inline'; object-src 'none'; frame-src http: https:; base-uri 'none'; frame-ancestors 'none'; form-action 'self'",
            "X-Frame-Options" to "DENY",
            "Referrer-Policy" to "no-referrer",
        )

    }
}
