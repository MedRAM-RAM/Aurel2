What's new in 1.8.0

- Stable release. Earlier test builds of 1.4 and 1.5 could not be installed over a newer version (Android refuses to go back to a lower version code); this one is numbered above every earlier release, with the same signing key.
- Monitored shows, like Sonarr: tap Monitor on a show and Aurel reads its episode list every 30 minutes, searches every wanted episode every 15 minutes until a release fits your settings, downloads and files it. Calendar, Wanted, History with a blocklist, Import (from your library or an addon list), quality cutoff with upgrades, and downloads that stall are blocklisted and the next release is tried.
- A season that is missing completely is looked for as one pack only if its size fits your limit and it has enough seeders (10 by default); otherwise the episodes are downloaded one by one.
- Automatic app updates: a new version is downloaded in the background (Wi-Fi only by default; Settings, App updates), verified by checksum and signing key, and you confirm the install. Updates are read from this repository's releases.

What's new in 1.7.0

- Library settings: "Suggest limits" picks a resolution and a size per download from your screen and the free space; you confirm before it applies.
- Settings > Feedback: suggest an idea or report a problem. It opens a GitHub page with your phone model, Android and app version filled in; you read it and send it yourself, Aurel sends nothing.
