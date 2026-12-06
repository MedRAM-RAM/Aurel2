# Third-party components

The Aurel APK contains binaries built from these projects by the scripts in `native/`.
Their source code is available from the upstream projects below; Aurel's modifications
are the patch files in `native/patches/`.

| Component | Version | License | Source |
|-----------|---------|---------|--------|
| PRoot (Termux fork) | 5.1.107.95 | GPL-2.0-or-later | https://github.com/termux/proot |
| talloc | 2.4.3 | LGPL-3.0-or-later | https://talloc.samba.org |
| FFmpeg | 9.0.2 (LGPL build, no GPL components enabled) | LGPL-2.1-or-later | https://ffmpeg.org |

Aurel's code is based on [Homedroid](https://github.com/sudiptacmd/homedroid) by Sudipta Goswami,
GPL-3.0.

## Downloaded at run time

These are not part of Aurel. They are downloaded from their official sources when you install
the corresponding module, and stay under their own licenses:

- Alpine Linux and its packages (Jellyfin, qBittorrent, aria2): https://alpinelinux.org
- Stremio addons you add in Discover (Cinemeta and OpenSubtitles v3 are added by default) are
  third-party web services; Aurel only calls their public addon protocol.
