What's new in 1.5.0

- Automatic app updates. Aurel checks for a new version every six hours in the background and downloads it on the network you choose (Settings, App updates: off, Wi-Fi only, any network; Wi-Fi only is the default). The download is checked against the release's SHA-256, and the app, version and signing key are verified before it is kept. A notification says it is ready; installing still asks you to confirm, as Android requires.
- Updates now come from the Aurel2 releases (the app was looking at a different repository, so it never saw them).
- Monitored shows: a season that is missing completely is first looked for as one season pack, but only if its size fits your limit and it has enough seeders (10 by default; change it, or turn season packs off, under Settings, Library and downloads). Otherwise, and in most cases, the episodes are downloaded one by one, and the pack is looked for again only every six hours.
