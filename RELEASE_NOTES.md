What's new in 1.0.0

- Aurel is now a home media server for one phone, written in Kotlin and based on Homedroid (GPL-3.0, Sudipta Goswami). New app id `com.aurel.home`.
- Modules: Jellyfin (Movies and Shows libraries made for you), qBittorrent and aria2.
- Sonarr, Radarr and Prowlarr are gone. Discover takes their place: search movies and shows through your Stremio addons, pick a stream or let Aurel pick the best one (resolution, size, seeders), and send it to the torrent client. For a show you can take one episode or a whole season pack.
- Organizer: finished downloads go into Movies and Shows with Jellyfin names and the IMDb id in the folder. Hard link (keeps seeding, no double space) or move. Better copies replace worse ones and the old file is kept for 7 days. Samples are skipped, extras and subtitles go with their video, and files it can't name wait for you in "Waiting for you". Every run can be previewed and undone.
- Subtitles in your languages are fetched from your subtitle addons after each import.
- Stremio library addon (port 7070, secret key in the address): play the organized library in Stremio on any device at home, with seeking and subtitles.
