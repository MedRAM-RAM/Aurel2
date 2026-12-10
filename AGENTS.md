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
- There is no web dashboard and no control port: every screen is native (`MobileUi`, `*Activity.kt`). Screens call the media engine in-process through `MediaHost.call` (same JSON API as `MediaEngine.handle`); only the Stremio library addon listens on a port (7070).
- No telemetry; only contact services the user installed or addons the user added.
  Two opt-outs the user can switch off: TMDB (only with the user's own key, `Tmdb`/`TmdbCore`) and the weekly
  tracker list from GitHub (`TrackersCore.LIST_URL`).

## Media
- `MediaEngine` owns Discover (`discover/*`) and the library (`library/*`), the request list
  and the 10 s ticker that watches the torrent clients (`TorrentClients`: qBittorrent Web API on
  127.0.0.1:8081, aria2 JSON-RPC on 6800).
- Folders (`MediaFoldersCore`/`MediaDirs`, `MediaFolders`): four, each settable on its own: `Downloads/Movies`,
  `Downloads/Shows`, `Movies`, `Shows` (default under `AurelMedia`); Alpine sees them under `/media` through proot binds.
  A download's kind is decided before it starts (Discover: the title's type; Downloads tab: from the name).
- `Organizer` + `OrganizerCore` file finished downloads into `Movies` and `Shows` with Jellyfin names, only after
  qBittorrent rechecked every piece (`MediaEngine.verify`); copies are size-checked before the download is deleted.
  Every run is journaled for undo; replaced files go to `.aurel-trash/<run>/` for 7 days.
- `DownloadsCore` (links, states, rates, filters; pure) and `DownloadHub` (`MediaEngine.downloads`): the download manager
  over aria2 (one batched `system.multicall` per poll) and qBittorrent. Screens: `DownloadsActivity` (list, add, limits),
  `DownloadActivity` (one download). All hub calls block: run them off the UI thread.
- `MediaNameCore` is checked against `ParserCorpusTest` (about 1,000 names from Sonarr's and GuessIt's tests, in
  `src/test/resources/corpus`); keep its pass rate from dropping.
- `LibraryAddon` (port 7070) is a Stremio addon for the home network; its key is a secret: never log it.

## Checks
- `./gradlew testDebugUnitTest lintDebug`.
- Memory and CPU figures live in `app/src/main/assets/resources.json`; the README repeats them.
