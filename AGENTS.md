# Aurel agent standards

Guidelines for contributors and coding agents working on Aurel (Kotlin, app id `com.aurel.home`).

## Architecture
- The app (`app/src/main/java/com/aurel/home/`) uses only the Android SDK and the Kotlin standard
  library. JVM tests use `junit` and `org.json`; add nothing else.
- Pure logic lives in `*Core.kt` files with no Android imports and JVM tests in `app/src/test`
  (`MediaNameCore`, `StremioCore`, `OrganizerCore`, `LibraryIndex`, `AppUpdatesCore`, …).
- Services (Jellyfin, qBittorrent, aria2) are Alpine processes under PRoot, declared in
  `app/src/main/assets/apps.json`. Every app needs an `update` driver (see `AppUpdatesCore`).
  Sonarr, Radarr and Prowlarr were removed on purpose: Discover, the organizer and the trackers replace them.
- There is no web dashboard and no control port: every screen is native (`MobileUi`, `*Activity.kt`). Screens call the media engine in-process through `MediaHost.call` (same JSON API as `MediaRoutes`); only the Stremio library addon listens on a port (7070).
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
- `Tracker` (rules, search, blocklist, followed lists, backup) with `SeriesTracker` + `SeriesCore` (series.json) and `MovieTracker` +
  `MovieCore` (movies.json): the monitored titles, Sonarr and Radarr style. Details are read again when something is near its date; a
  wanted title is searched through the stream addons every 15 min at first, then less often (`searchDelay`), until a release fits the
  user's settings. The engine tick drives it on background threads and fails downloads that stall, vanish or end in error (blocklist,
  next release). Rules are pure and tested (`SeriesCoreTest`, `TrackerRulesTest`). The API is `series/*` and `movies/*` in `MediaRoutes`.
- Addons are asked in parallel through `AddonPool` (time limits, a rest for addons that keep failing). Downloads wait on `HoldCore` /
  `DownloadGuard` (Wi-Fi only, battery, heat, full drive).
- Screens: `TitleActivity` (one title: play, download, monitor, fix the match, delete), `LibraryActivity` (posters and Monitored),
  `MonitoredActivity` (calendar, wanted, history, import), `OrganizerActivity` (imports that wait, runs, undo), `MediaSettingsActivity`
  (quality, folders, downloads, subtitles, devices). One setting lives in one place.
- An error the user can act on is a `Told(R.string.…)`; every other thrown text is for the log, in English.
- `Updater` updates the app itself from this repository's releases; `UpdateJobService` (JobScheduler, every 6 h on the network the user chose)
  runs `Updater.autoDownload`: it stages the verified APK in `files/updates/` and notifies; installing always needs the user's confirmation.
- `DownloadsCore` (links, states, rates, filters; pure) and `DownloadHub` (`MediaEngine.downloads`): the download manager
  over aria2 (one batched `system.multicall` per poll) and qBittorrent. Screens: `DownloadsActivity` (list, add, limits),
  `DownloadActivity` (one download). All hub calls block: run them off the UI thread.
- `MediaNameCore` is checked against `ParserCorpusTest` (about 1,000 names from Sonarr's and GuessIt's tests, in
  `src/test/resources/corpus`); keep its pass rate from dropping.
- `LibraryAddon` (port 7070) is a Stremio addon for the home network; its key is a secret: never log it.

## Checks
- `./gradlew testDebugUnitTest lintDebug`.
- Memory and CPU figures live in `app/src/main/assets/resources.json`; the README repeats them.
