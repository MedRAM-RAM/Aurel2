What's new in 1.4.0

- Monitored shows, like Sonarr. Open a show in Discover and tap Monitor: Aurel asks which episodes you want (all, new ones only, missing and new, first season, none) and then looks after the show on its own. Library has a new Monitored tab with every show and how many episodes are in.
- Every 30 minutes the episode list of each monitored show is read again. When an episode has aired and is not in the library it becomes wanted, and Aurel searches the stream addons for it every 15 minutes until a release fits your settings (largest resolution, largest size, minimum seeders, no camera recordings). Episodes that aired more than a week ago are searched every 15 minutes for a day, then hourly, then every six hours, to spare the battery and the addons.
- A season that has aired completely is searched as one season pack before episode by episode.
- Quality and upgrades: set an "upgrade until" resolution; an episode below it is replaced when a better release appears in the first two weeks after it airs. A show can have its own maximum, cutoff and upgrade setting.
- Failed downloads are handled: a download that stalls for hours or disappears from the torrent client is removed, its release goes on the blocklist and the next release is tried. Remove a release from the blocklist whenever you want.
- New screens: Calendar (a week back, a month ahead), Wanted (what is still being looked for and how the search is going, with Search now), History (what was grabbed, what failed and why, and the blocklist) and Import.
- Import shows from your library, or from any show list an addon offers; follow a list and new shows from it are added every 12 hours.
- Settings, Library and downloads has a new Monitored shows section: automatic search, upgrades, cutoff, minimum seeders and when to give up on a stalled download.
- Monitoring searches and downloads while the server is running.
