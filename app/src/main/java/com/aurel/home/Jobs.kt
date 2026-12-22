package com.aurel.home

/** State of the current (or last) app install/uninstall, shown by [AppsActivity]. */
object Jobs {
    @Volatile var title: String? = null; private set
    /** The ids of the apps it is about. */
    @Volatile var apps: Set<String> = emptySet(); private set
    @Volatile var running = false; private set
    @Volatile var error: String? = null; private set
    val log = LogRing(400)

    fun begin(title: String, apps: Collection<String>) {
        this.title = title
        this.apps = apps.toSet()
        error = null
        running = true
        log.add("── $title")
    }

    fun step(title: String) {
        this.title = title
        log.add("── $title")
    }

    fun finish(error: String?) {
        this.error = error
        running = false
        log.add(if (error == null) "── done" else "── failed: $error")
    }

    fun line(s: String) = log.add(s)
}
