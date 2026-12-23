# Aurel: a home media server on an Android phone

[![GPL-3.0](https://img.shields.io/badge/license-GPL--3.0-3ddc84)](LICENSE)
![Android 9+](https://img.shields.io/badge/Android-9%2B-3ddc84)
![ARM64](https://img.shields.io/badge/ABI-arm64--v8a-00e5ff)

Aurel runs Jellyfin and a torrent client on an Android phone, without root, and adds what an
*arr stack used to do with less: find a movie or show through your Stremio addons, download it, and
file it in the library under the right name. Everything is controlled from the app itself: no web dashboard, no open control port.

**[Download](https://github.com/MedRAM-RAM/Aurel2/releases)** · App id `com.aurel.home` · ARM64 phones

## What it does

The bar at the bottom has Overview, Discover, Library, Downloads and Settings. Settings holds
quality, folders, downloads and subtitles, the Stremio/Nuvio addons, the apps and the language (English or Arabic).

- **Discover**: search saved titles in Watch later locally by name or year. Search movies and shows through the Stremio addons you add (Cinemeta and
  OpenSubtitles v3 come pre-installed). Streams from every addon are ranked by resolution, size
  limit and seeders; download the best one with one tap or choose. Shows: one episode or a season pack.
- **Downloads**: one download manager for torrents and ordinary files. Share or paste links (http, https, ftp,
  sftp, magnet, .torrent, .metalink) or open a magnet or .torrent from the browser; aria2 (several
  connections per file, resumes) and qBittorrent do the work. Live progress, queue, speed limits, per-file
  choice in a torrent, retry, remove with or without files.
- **Organizer**: finished downloads land in `Movies/Title (Year) [imdbid-tt…]/` and
  `Shows/Title (Year) [imdbid-tt…]/Season 01/` as Jellyfin expects. Hard link (keeps seeding) or move,
  quality upgrades (the replaced file is kept for 7 days), samples skipped, extras and subtitles kept
  with their video, discs "CD1/CD2" joined as "- part1/- part2", a preview of every run and undo. Release names
  are read like Sonarr and GuessIt do (anime, daily shows, multi-episode files, languages, editions). Files it cannot name wait for you.
- **Library**: your movies and shows as posters. A title's page plays it, finds subtitles, fixes a wrong match or deletes it.
- **Monitored**: what Sonarr and Radarr do. Tap Monitor on a movie or a show, or import a whole library or a list from an addon.
  Aurel searches your addons when something comes out, again and again until a release fits your settings (resolution, size, codec,
  HDR, words, seeders), downloads and files it, upgrades it up to the quality you chose, and blocks releases that stall or fail and
  takes the next one. With a calendar, a wanted list, a history and quality settings per title.
- **Subtitles**: fetched in your languages from your subtitle addons after each import.
- **Stremio library addon**: `http://<phone>:7070/<key>/manifest.json` puts the library in Stremio on
  any device at home, with seeking and its subtitles. Off by default.

## Updates

Open Settings → App updates to check for a stable release, see the changes and install it.
Automatic downloads can be disabled or restricted to unmetered Wi-Fi. Installation requires
confirmation. If downloading manually, use the [latest release](https://github.com/MedRAM-RAM/Aurel2/releases/latest)
and check the APK against the published SHA-256. The public debug key alone does not prove origin.

## Modules and what they cost

| Module | Memory | CPU |
|--------|--------|-----|
| Jellyfin | 200–450 MB | high when converting video |
| qBittorrent | 40–150 MB | medium |
| aria2 | 10–30 MB | low |
| Stremio library addon | 5–20 MB | low |

Services run as Alpine Linux processes under PRoot, downloaded from Alpine when you install them.

## Building

```sh
native/build-all.sh arm64-v8a      # proot and ffmpeg, needs the Android NDK
./gradlew testDebugUnitTest assembleRelease
```

Release signing: `keystore.properties` locally (see `keystore.properties.example`) or the
`AUREL_KEYSTORE_BASE64`, `AUREL_KEYSTORE_PASSWORD`, `AUREL_KEY_ALIAS` and `AUREL_KEY_PASSWORD`
repository secrets in CI. Without them builds are signed with `app/debug.keystore`, a public key.

## Credits and license

Aurel is based on [Homedroid](https://github.com/sudiptacmd/homedroid) by **Sudipta Goswami**, and
like it is licensed under the [GNU GPL v3](LICENSE). Bundled and downloaded components:
[THIRD_PARTY.md](THIRD_PARTY.md).
