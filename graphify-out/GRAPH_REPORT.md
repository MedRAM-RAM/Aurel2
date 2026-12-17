# Graph Report - Aurel2  (2026-12-17)

## Corpus Check
- 149 files · ~111,848 words
- Verdict: corpus is large enough that graph structure adds value.
- Unclassified: 38 file(s) not represented in the graph (top: .xml 13, .patch 12, (none) 4)
- WARNING: 38 of 187 files seen (20%) have no supported extractor and are missing from this graph entirely. It may look complete while representing only part of the codebase.

## Summary
- 2369 nodes · 5362 edges · 117 communities (69 shown, 48 thin omitted)
- Extraction: 96% EXTRACTED · 4% INFERRED · 0% AMBIGUOUS · INFERRED: 215 edges (avg confidence: 0.86)
- Token cost: 0 input · 0 output

## Graph Freshness
- Built from commit: `e1a8c9e8`
- Run `git rev-parse HEAD` and compare to check if the graph is stale.
- Run `graphify update .` after code changes (no API cost).

## Community Hubs (Navigation)
- Icon
- DownloadsActivity
- SecretStore.kt
- AppArchive.kt
- DiscoverActivity
- OrganizerCore
- MediaNameCore.kt
- MediaHost
- AppUpdatesCore
- MobileUi.kt
- Http.kt
- StremioCore
- StorageCoreTest
- Torrent
- AppsActivity
- LocaleCore
- Alpine
- MainActivity
- MediaEngine.kt
- ServerService
- ThermalCoreTest
- steps
- AppDef
- MobileUi
- .text
- ServerWidget.kt
- Daemon
- Tar
- LinkType
- AlpineTrustCoreTest
- Test
- .route
- Icons.kt
- Apps
- Downloads.kt
- TypeStyle
- AppLock.kt
- LockActivity.kt
- UiWidgets.kt
- attributes
- SeriesTracker
- unprompted — Direction Protocol
- AppLockCore
- .card
- onCreate
- attributes
- AppLock
- ListRow
- NetworkCore
- DownloadsCore
- TraktCore
- DownloadActivity
- body
- build.yml
- TitleActivity
- Config
- OrganizerActivity.kt
- DownloadsActivity.kt
- The Unprompted Manifesto & Banned Patterns
- .dp
- TmdbCore
- DownloadsCoreTest
- 1. Curated Tinted Palettes (Zero Neon Slop)
- Aurel: a home media server on an Android phone
- ioexception
- TrackersCore
- Workflow
- Trakt
- ModuleResources
- Changelog
- unprompted-a11y — Contrast, Keyboard & Human Affordances
- unprompted-copywriting — Direct Prose & Interface Copy
- unprompted-ui — Interface Composition, Motion & Web Vitals
- .matches
- .scansMoviesAndShowsAndAnswersLikeAStremioAddon
- TorrentClient
- LibraryIndex
- SeriesActivity
- JobsTest.kt
- Scrobbler.kt
- Device.kt
- 1. Comment hygiene: delete what restates the code (`W-04`)
- unprompted-mobile — Responsive Reflow & Touch Ergonomics
- contact_links
- .draw
- AddonsActivity
- MediaUi.kt
- Notes for Claude Code (Aurel)
- Layouts & Micro-Interactions Reference
- LibraryActivity
- Updater.kt
- Contributing
- setup-dev.sh
- MediaDirs
- .claude/CLAUDE.md
- dev.sh script
- Http
- MediaFolders
- FeedbackCore
- .match
- MediaNotices
- ButtonKind
- build-all.sh script
- on
- UiText

## God Nodes (most connected - your core abstractions)
1. `Icon` - 108 edges
2. `MobileUi` - 69 edges
3. `SeriesTracker` - 57 edges
4. `Config` - 44 edges
5. `StremioCore` - 42 edges
6. `Alpine` - 41 edges
7. `AppDef` - 39 edges
8. `AppsActivity` - 35 edges
9. `DownloadsActivity` - 34 edges
10. `DownloadsCore` - 31 edges

## Surprising Connections (you probably didn't know these)
- `Media` --references--> `DownloadsActivity`  [INFERRED]
  AGENTS.md → app/src/main/java/com/aurel/home/DownloadsActivity.kt
- `Media` --references--> `DownloadsCore`  [INFERRED]
  AGENTS.md → app/src/main/java/com/aurel/home/DownloadsCore.kt
- `Media` --references--> `LibraryActivity`  [INFERRED]
  AGENTS.md → app/src/main/java/com/aurel/home/LibraryActivity.kt
- `Media` --references--> `LibraryAddon`  [INFERRED]
  AGENTS.md → app/src/main/java/com/aurel/home/LibraryAddon.kt
- `Architecture` --references--> `LibraryIndex`  [INFERRED]
  AGENTS.md → app/src/main/java/com/aurel/home/LibraryAddon.kt

## Import Cycles
- None detected.

## Communities (117 total, 48 thin omitted)

### Community 0 - "Icon"
Cohesion: 0.02
Nodes (89): Icon, Alert, Battery, Bell, Bolt, Bookmark, Calendar, Camera (+81 more)

### Community 1 - "DownloadsActivity"
Cohesion: 0.17
Nodes (3): DownloadsActivity, Row, background()

### Community 2 - "SecretStore.kt"
Cohesion: 0.07
Nodes (8): KeystoreSealer, SecretEnvelope, Sealer, SecretStore, SecretEnvelopeTest, Sealer, JceSealer, UpdaterTest

### Community 3 - "AppArchive.kt"
Cohesion: 0.06
Nodes (8): AppArchive, Root, SimpleFileVisitor, ModuleConnection, ImageConfig, AppArchiveTest, ModuleConnectionCoreTest, OciTest

### Community 4 - "DiscoverActivity"
Cohesion: 0.06
Nodes (15): DiscoverActivity, TextWatcher, DiscoverCore, Era, ANY, NEW, NOUGHTS, OLDER (+7 more)

### Community 5 - "OrganizerCore"
Cohesion: 0.08
Nodes (22): load(), Result, reviewCount(), save(), stateJson(), Tracked, OrganizerCore, Action (+14 more)

### Community 6 - "MediaNameCore.kt"
Cohesion: 0.06
Nodes (17): DnsConfig, LibraryDeleteCore, extension(), isSubtitle(), isVideo(), Marker, parse(), Parsed (+9 more)

### Community 8 - "AppUpdatesCore"
Cohesion: 0.10
Nodes (5): statusFor(), AppUpdatesCore, ParsedVersion, UpdateInfo, AppUpdatesCoreTest

### Community 9 - "MobileUi.kt"
Cohesion: 0.05
Nodes (10): Haptic, Confirm, Reject, Tick, ToggleOff, ToggleOn, Bars, AccessibilityDelegate (+2 more)

### Community 11 - "StremioCore"
Cohesion: 0.06
Nodes (19): BackupCore, Addon, Restored, Stremio, Addon, CatalogRef, StreamResult, Subtitle (+11 more)

### Community 12 - "StorageCoreTest"
Cohesion: 0.11
Nodes (5): Storage, Volume, StorageCore, VolumeCandidate, StorageCoreTest

### Community 13 - "Torrent"
Cohesion: 0.19
Nodes (4): QBittorrent, Torrent, TorrentClients, TorrentFile

### Community 14 - "AppsActivity"
Cohesion: 0.11
Nodes (3): AppsActivity, Card, OnQueryTextListener

### Community 15 - "LocaleCore"
Cohesion: 0.16
Nodes (4): LocaleCore, AppLocale, attachBaseContext(), LocaleCoreTest

### Community 17 - "MainActivity"
Cohesion: 0.09
Nodes (3): Device, MainActivity, Metrics

### Community 18 - "MediaEngine.kt"
Cohesion: 0.22
Nodes (17): Media, downloading(), freeAt(), guardSpace(), host(), identity(), loadRequests(), mediaDirs() (+9 more)

### Community 21 - "steps"
Cohesion: 0.09
Nodes (27): needs, permissions, runs-on, steps, runs-on, steps, AUREL_KEY_ALIAS, AUREL_KEY_PASSWORD (+19 more)

### Community 23 - "MobileUi"
Cohesion: 0.12
Nodes (6): MobileUi, Field, GroupLayout, FrameLayout, Segmented, SwitchRow

### Community 24 - ".text"
Cohesion: 0.20
Nodes (9): Banner, GaugeTile, Pill, Tone, Error, Neutral, Primary, Success (+1 more)

### Community 25 - "ServerWidget.kt"
Cohesion: 0.09
Nodes (4): BootReceiver, ServerTile, ServerWidget, UpdateJobService

### Community 26 - "Daemon"
Cohesion: 0.09
Nodes (11): Setsid, Stat, LogRing, Supervisor, Daemon, State, BACKOFF, RUNNING (+3 more)

### Community 28 - "LinkType"
Cohesion: 0.18
Nodes (9): LinkType, FTP, HTTP, INFO_HASH, INVALID, MAGNET, METALINK_URL, SFTP (+1 more)

### Community 33 - "Apps"
Cohesion: 0.22
Nodes (4): Apps, ServiceDef, UpdateSpec, AppsTest

### Community 34 - "Downloads.kt"
Cohesion: 0.21
Nodes (12): AddResult, ariaItem(), ariaSnapshot(), ClientInfo, Details, details(), FileEntry, installed() (+4 more)

### Community 35 - "TypeStyle"
Cohesion: 0.08
Nodes (16): Palette, Shape, Space, TypeStyle, BodyLarge, BodyMedium, BodySmall, DisplaySmall (+8 more)

### Community 38 - "UiWidgets.kt"
Cohesion: 0.07
Nodes (8): OnPreDrawListener, AdaptiveGrid, FlowLayout, LinearProgress, M3Switch, AnimatorListenerAdapter, Motion, RingGauge

### Community 39 - "attributes"
Cohesion: 0.12
Nodes (16): description, label, options, placeholder, render, value, body, attributes (+8 more)

### Community 40 - "SeriesTracker"
Cohesion: 0.05
Nodes (26): SeriesCore, CalendarEntry, Episode, Monitor, ALL, FIRST, FUTURE, MISSING (+18 more)

### Community 41 - "unprompted — Direction Protocol"
Cohesion: 0.12
Nodes (15): Access — A-01 to A-12, Audit split, Check status and verdict, Direction — D-01 to D-12, Direction report, Evidence — E-01 to E-11, Motion & Media — M-01 to M-10, Structure — S-01 to S-12 (+7 more)

### Community 43 - ".card"
Cohesion: 0.40
Nodes (4): CardKind, Elevated, Filled, Outlined

### Community 44 - "onCreate"
Cohesion: 0.29
Nodes (12): bind(), editDns(), editor(), languageName(), lockLabel(), lockValue(), onCreate(), onResumeUnlocked() (+4 more)

### Community 45 - "attributes"
Cohesion: 0.13
Nodes (14): description, label, placeholder, render, value, body, attributes, id (+6 more)

### Community 47 - "ListRow"
Cohesion: 0.17
Nodes (5): ListRow, Trailing, Chevron, External, None

### Community 50 - "DownloadsCore"
Cohesion: 0.07
Nodes (30): DownloadsCore, AddOptions, Filter, ACTIVE, ALL, DONE, FAILED, PAUSED (+22 more)

### Community 51 - "TraktCore"
Cohesion: 0.11
Nodes (9): TraktCore, Act, PAUSE, START, STOP, Play, Shelf, Step (+1 more)

### Community 52 - "DownloadActivity"
Cohesion: 0.19
Nodes (3): DownloadActivity, SwitchHolder, LinearMeter

### Community 53 - "body"
Cohesion: 0.17
Nodes (11): label, placeholder, body, attributes, id, type, validations, description (+3 more)

### Community 54 - "build.yml"
Cohesion: 0.13
Nodes (7): concurrency, cancel-in-progress, group, env, ABIS, NDK_VERSION, name

### Community 56 - "Config"
Cohesion: 0.17
Nodes (3): Config, Services, Spec

### Community 59 - "The Unprompted Manifesto & Banned Patterns"
Cohesion: 0.18
Nodes (10): 1. Color & Surface Bans, 2. Layout & Structural Bans, 3. Typography & Hierarchy Bans, 4. Motion & Interaction Bans, 5. Copywriting, Microcopy & Placeholder Bans, Pre-Delivery Self-Check (5 Questions), Strictly Banned Content Habits, Strictly Banned Phrases (+2 more)

### Community 60 - ".dp"
Cohesion: 0.18
Nodes (4): poster(), posterGrid(), Sheet, UiButton

### Community 61 - "TmdbCore"
Cohesion: 0.15
Nodes (7): Architecture, Aurel agent standards, Checks, Tmdb, TmdbCore, Hit, TmdbCoreTest

### Community 63 - "1. Curated Tinted Palettes (Zero Neon Slop)"
Cohesion: 0.20
Nodes (9): 1. Curated Tinted Palettes (Zero Neon Slop), 2. Curated Font Pairings, 3. Fluid Optical Type Scale (`clamp()`), 4. Concentric Border Radius & Hairline Discipline, Direction A — Warm Editorial Paper (Light), Direction B — Architectural Obsidian (Dark), Direction C — Swiss Mineral & Forest (Light), Direction D — Industrial Cobalt & Stone (Light) (+1 more)

### Community 64 - "Aurel: a home media server on an Android phone"
Cohesion: 0.20
Nodes (8): Aurel: a home media server on an Android phone, Building, Credits and license, Modules and what they cost, What it does, Downloaded at run time, Test data, Third-party components

### Community 66 - "TrackersCore"
Cohesion: 0.16
Nodes (3): refreshTrackers(), TrackersCore, MediaFoldersCoreTest

### Community 67 - "Workflow"
Cohesion: 0.22
Nodes (8): Built-in art-directed archetypes, Glass / blur direction, Step 1: Anchor domain & audience (never invent in a vacuum), Step 2: Write `DESIGN.md` at the project root, Step 3: Verify contrast math (`A-01`, `E-03`), Step 4: Emit matching CSS variables, unprompted-direction — Art-Directed Archetypes & `DESIGN.md` Engine, Workflow

### Community 70 - "Changelog"
Cohesion: 0.15
Nodes (11): 1.0.0, 1.0.1, 1.1.0, 1.2.0, 1.3.0, 1.4.0, 1.5.0, 1.6.0 (+3 more)

### Community 71 - "unprompted-a11y — Contrast, Keyboard & Human Affordances"
Cohesion: 0.25
Nodes (7): 1. Measured contrast floors (`A-01`, `E-03`), 2. Keyboard, focus & landmarks (`A-02`, `A-03`, `A-04`), 3. Accessible names, forms & non-color states (`A-05`, `A-06`, `A-07`), 4. Touch, preference, media & reflow (`A-08`, `A-09`, `A-10`, `A-11`, `A-12`), 5. Evidence to attach (`E-03`, `E-04`, `E-05`), Required thresholds (WCAG 2.2), unprompted-a11y — Contrast, Keyboard & Human Affordances

### Community 72 - "unprompted-copywriting — Direct Prose & Interface Copy"
Cohesion: 0.25
Nodes (7): 1. Headlines & value claims (`W-01`, `W-02`), 2. Eliminate LLM sentence fingerprints (`W-04`, `W-06`), 3. Microcopy, controls & error states (`W-03`, `W-05`, `W-07`, `W-08`, `S-12`, `A-07`), 4. Voice consistency & localization (`W-09`, `W-10`), Never invent numbers or quotes (`W-02`), State mechanism + concrete outcome, unprompted-copywriting — Direct Prose & Interface Copy

### Community 73 - "unprompted-ui — Interface Composition, Motion & Web Vitals"
Cohesion: 0.25
Nodes (7): 1. Check direction first (`D-01`), 2. Spatial composition & anti-template choreography (`S-01`, `S-02`, `S-03`, `S-04`), 3. Surface, border & chromatic restraint (`D-02`, `D-06`, `D-07`, `D-09`, `D-11`, `M-03`), 4. Typographic mechanics (`D-03`, `D-04`, `S-08`), 5. Tactile controls, motion & Core Web Vitals (`M-01…M-10`, `E-08`), Replace predictable blocks, unprompted-ui — Interface Composition, Motion & Web Vitals

### Community 76 - "TorrentClient"
Cohesion: 0.19
Nodes (3): Apps, Aria2, TorrentClient

### Community 77 - "LibraryIndex"
Cohesion: 0.22
Nodes (3): FileServe, LibraryIndex, Item

### Community 80 - "Scrobbler.kt"
Cohesion: 0.18
Nodes (3): MediaListener, Scrobbler, Snap

### Community 82 - "1. Comment hygiene: delete what restates the code (`W-04`)"
Cohesion: 0.33
Nodes (5): 1. Comment hygiene: delete what restates the code (`W-04`), 2. Structural anti-slop in implementation (`W-05`, `M-10`), Immediately delete, Keep comments only when they carry non-obvious signal, unprompted-code — Clean, Human-Written Source Hygiene

### Community 83 - "unprompted-mobile — Responsive Reflow & Touch Ergonomics"
Cohesion: 0.33
Nodes (5): 1. Zero unintended horizontal scroll (`S-10`, `E-05`), 2. Touch target & spacing ergonomics (`A-08`), 3. Responsive priority (`S-09`), 4. Zoom & reflow (`A-12`, `E-02`), unprompted-mobile — Responsive Reflow & Touch Ergonomics

### Community 84 - "contact_links"
Cohesion: 0.33
Nodes (5): blank_issues_enabled, contact_links, about, name, url

### Community 87 - "MediaUi.kt"
Cohesion: 0.17
Nodes (4): chooseMonitor(), Posters, sizeText(), text()

### Community 88 - "Notes for Claude Code (Aurel)"
Cohesion: 0.40
Nodes (4): graphify, Notes for Claude Code (Aurel), Releases, Working here

### Community 89 - "Layouts & Micro-Interactions Reference"
Cohesion: 0.40
Nodes (4): 1. Pattern: Full-Bleed Art-Directed Hero (`DESIGN.md` Driven), 2. Pattern: Workspace-First or Structured Table (Instead of 3 Feature Cards), 3. Machined Tactile Buttons, Keycaps & Spring Choreography, Layouts & Micro-Interactions Reference

### Community 90 - "LibraryActivity"
Cohesion: 0.29
Nodes (3): LibraryActivity, GridItem, MobileActivity

### Community 91 - "Updater.kt"
Cohesion: 0.27
Nodes (10): check(), fail(), install(), installLatest(), json(), set, staged(), stagedFile() (+2 more)

### Community 92 - "Contributing"
Cohesion: 0.50
Nodes (3): Before a pull request, Contributing, Development setup

### Community 93 - "setup-dev.sh"
Cohesion: 0.67
Nodes (3): fetch(), JAVA_HOME, setup-dev.sh script

### Community 102 - "Http"
Cohesion: 0.20
Nodes (3): Http, OutputStream, NullOutput

### Community 103 - "MediaFolders"
Cohesion: 0.24
Nodes (6): MediaFolders, Kind, DL_MOVIES, DL_SHOWS, MOVIES, SHOWS

### Community 104 - "FeedbackCore"
Cohesion: 0.22
Nodes (5): FeedbackCore, Device, QualityCore, Suggestion, QualityFeedbackTest

### Community 107 - "ButtonKind"
Cohesion: 0.25
Nodes (7): ButtonKind, Danger, DangerText, Filled, Outlined, Text, Tonal

### Community 108 - "build-all.sh script"
Cohesion: 0.33
Nodes (4): build-all.sh script, build-ffmpeg.sh script, fetch(), build-proot.sh script

### Community 109 - "on"
Cohesion: 0.40
Nodes (5): on, pull_request, push, workflow_dispatch, branches

## Knowledge Gaps
- **192 isolated node(s):** `DEFAULT`, `NEWEST`, `OLDEST`, `NAME`, `ANY` (+187 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 566 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **48 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **Why does `Icon` connect `Icon` to `Icons.kt`, `TorrentClient`, `ListRow`, `MobileUi`, `.text`, `.dp`, `.build`?**
  _High betweenness centrality (0.123) - this node is a cross-community bridge._
- **Are the 2 inferred relationships involving `MobileUi` (e.g. with `Architecture` and `.onCreate()`) actually correct?**
  _`MobileUi` has 2 INFERRED edges - model-reasoned connections that need verification._
- **What connects `DEFAULT`, `NEWEST`, `OLDEST` to the rest of the system?**
  _192 weakly-connected nodes found - possible documentation gaps or missing edges._
- **Should `Icon` be split into smaller, more focused modules?**
  _Cohesion score 0.02247191011235955 - nodes in this community are weakly interconnected._
- **Why does `Config` connect `Config` to `SecretStore.kt`, `DiscoverActivity`, `MediaNameCore.kt`, `MediaHost`, `StremioCore`, `AppsActivity`, `LocaleCore`, `MainActivity`, `MediaEngine.kt`, `ServerService`, `AppDef`, `ServerWidget.kt`, `Apps`, `TypeStyle`, `LockActivity.kt`, `SeriesTracker`, `onCreate`, `TitleActivity`, `OrganizerActivity.kt`, `Trakt`, `Scrobbler.kt`, `.draw`, `Updater.kt`, `MediaFolders`, `MediaNotices`?**
  _High betweenness centrality (0.122) - this node is a cross-community bridge._
- **Are the 2 inferred relationships involving `SeriesTracker` (e.g. with `Media` and `MediaEngine.kt`) actually correct?**
  _`SeriesTracker` has 2 INFERRED edges - model-reasoned connections that need verification._
- **Should `SecretStore.kt` be split into smaller, more focused modules?**
  _Cohesion score 0.0746606334841629 - nodes in this community are weakly interconnected._