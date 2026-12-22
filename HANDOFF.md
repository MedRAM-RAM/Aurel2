# Handoff (delete when the task ends)
Objective: full overhaul to 1.11.0 (versionCode 112): complete Sonarr+Radarr replacement, fast addons, settings regrouped, dead code out.
Branch `claude/modest-maxwell-hen668`. Never push without the version bump (or `[skip ci]`).

Done: engine (MediaEngine, MediaRoutes, Tracker + SeriesTracker + MovieTracker, Library, AddonPool, HoldCore/DownloadGuard, JsonFile),
Downloads.kt fixes, MediaNotices.failed, dead code removed (Oci, PyPI/stamp updates, NetworkCore, AppArchive, HTTP TLS/WebSocket). Tests green.

Remaining: UI for movie tracker (TitleActivity, LibraryActivity, SeriesActivity use new keys `items`), Addons health/configure, Stremio.keepCopies
calls, library delete/rematch/subtitles, settings regroup + release preferences + download limits, full backup (Tracker.backup/restore),
LAN address + Play, first-run card, AppsActivity strings, CI overwrite guard, notifications Stop action, version bump, README/AGENTS/CHANGELOG/RELEASE_NOTES,
lint, release build, graphify update, push, wait for CI, report link + size.

Routes: see MediaRoutes.kt and Tracker.route. Checks: `./gradlew testDebugUnitTest lintDebug` (ANDROID_HOME=/opt/asdk).
