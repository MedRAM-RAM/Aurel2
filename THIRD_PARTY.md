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

## Dashboard module artwork

The marks in `app/src/main/assets/module-icons` identify the corresponding upstream projects and
belong to their owners. License texts: [`module-icons/LICENSES.txt`](app/src/main/assets/module-icons/LICENSES.txt).

| Local asset | Upstream artwork | Upstream license |
|-------------|------------------|------------------|
| jellyfin.png | [jellyfin/jellyfin-ux/branding/SVG/icon-transparent.svg](https://github.com/jellyfin/jellyfin-ux/blob/69a2b7b1237732a134dd501ff55b9404cf2d1601/branding/SVG/icon-transparent.svg) | CC BY-SA 4.0 |
| qbittorrent.png | [qbittorrent/qBittorrent/dist/unix/menuicons/64x64/apps/qbittorrent.png](https://github.com/qbittorrent/qBittorrent/blob/7502f6cfa6d62579a8ec372d068bde0b947a28c8/dist/unix/menuicons/64x64/apps/qbittorrent.png) | GPL-3.0-or-later |

## Downloaded at run time

These are not part of Aurel. They are downloaded from their official sources when you install
the corresponding module, and stay under their own licenses:

- Alpine Linux and its packages (Jellyfin, qBittorrent, aria2): https://alpinelinux.org
- Stremio addons you add in Discover (Cinemeta and OpenSubtitles v3 are added by default) are
  third-party web services; Aurel only calls their public addon protocol.
