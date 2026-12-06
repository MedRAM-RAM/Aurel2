# Aurel agent standards

Guidelines for contributors and coding agents working on Aurel (Kotlin, app id `com.aurel.home`).

## Architecture
- The app (`app/src/main/java/com/aurel/home/`) uses only the Android SDK and the Kotlin standard
  library. JVM tests use `junit` and `org.json`; add nothing else.
- Pure logic lives in `*Core.kt` files with no Android imports and JVM tests in `app/src/test`
  (`MediaNameCore`, `StremioCore`, `OrganizerCore`, `LibraryIndex`, `AppUpdatesCore`, …).
- Services (Jellyfin, qBittorrent, aria2) are Alpine processes under PRoot, declared in
  `app/src/main/assets/apps.json`. Every app needs an `update` driver (see `AppUpdatesCore`).
  Sonarr, Radarr and Prowlarr were removed on purpose: Discover and the organizer replace them.
- `app/src/main/assets/dashboard.html` is one file with no build step. Pages register with
  `registerPage`, actions go through `ACT`. Keep the `// ---- …` section markers.
- `GET /api/modules` and `GET /api/overview` are polled: never do network I/O inside them.
- No telemetry; only contact services the user installed or addons the user added.

## Media
- `MediaEngine` owns Discover (`/api/discover/*`) and the library (`/api/library/*`), the request list
  and the 10 s ticker that watches the torrent clients (`TorrentClients`: qBittorrent Web API on
  127.0.0.1:8081, aria2 JSON-RPC on 6800).
- `Organizer` + `OrganizerCore` file downloads under `Movies` and `Shows` with Jellyfin names; every run
  is journaled for undo; replaced files go to `.aurel-trash/<run>/` for 7 days.
- `LibraryAddon` (port 7070) is a Stremio addon for the home network; its key is a secret: never log it.

## Checks
- `./gradlew testDebugUnitTest lintDebug` and `node --test tests/*.test.cjs`.
- Memory and CPU figures live in `app/src/main/assets/resources.json`; the README repeats them.
