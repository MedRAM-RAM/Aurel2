What's new in 1.3.0

- New Downloads tab: a full download manager for torrents and ordinary files. Add links (http, https, ftp, sftp, magnet, .torrent, .metalink, a bare info hash) or pick a .torrent file; choose the folder, connections per server, a speed limit, a login, referer, cookie or extra headers.
- Live list with progress, speed, time left and state; filter (all, active, paused, done, failed), search and sort; pause, resume, start now, retry, remove with or without the files, and a queue you can reorder.
- A page per download: numbers, folder, per-download speed limit, the files of a torrent (download only the ones you pick), trackers and sources.
- Global speed limits, downloads at the same time, pause all, resume all, clear finished, and "File into the library".
- aria2 is the engine for direct files and torrents (several connections per file, resumes after a restart); qBittorrent still works. Magnet links and .torrent files opened from the browser or a file manager arrive in the Downloads tab. The Overview shows a line while something downloads.
- The organizer reads release names much better: tested against about 1,000 real names from the Sonarr and GuessIt test suites (anime fansub names, daily shows, multi-episode files, 103/1013 numbering, languages, editions, CD1/CD2 parts, scene abbreviations in a named folder, shows named only by their season folder). Movies split over discs are filed as "- part1", "- part2".
