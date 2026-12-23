# Graph Report - Aurel2  (2026-12-23)

## Corpus Check
- 159 files · ~115,318 words
- Verdict: corpus is large enough that graph structure adds value.
- Unclassified: 38 file(s) not represented in the graph (top: .xml 13, .patch 12, (none) 4)

## Summary
- 2573 nodes · 5926 edges · 135 communities (76 shown, 59 thin omitted)
- Extraction: 94% EXTRACTED · 6% INFERRED · 0% AMBIGUOUS · INFERRED: 362 edges (avg confidence: 0.86)
- Token cost: 0 input · 0 output

## Graph Freshness
- Built from commit: `4483f8cf`
- Run `git rev-parse HEAD` and compare to check if the graph is stale.
- Run `graphify update .` after code changes (no API cost).

## Community Hubs (Navigation)
- Icon
- DownloadsActivity
- .put
- .of
- DiscoverActivity
- OrganizerCore
- .servers
- Paths
- Tracker
- MobileUi.kt
- Http.kt
- StremioCore
- StorageCoreTest
- MediaEngine.kt
- AppsActivity
- Uri
- Alpine
- MainActivity
- Media
- ServerService
- ThermalCoreTest
- steps
- SeriesTracker
- MobileUi
- Banner
- ServerWidget.kt
- Daemon
- Tar
- AddonPool.kt
- AlpineTrustCoreTest
- Test
- Request
- Icons.kt
- Apps
- Downloads.kt
- TypeStyle
- MovieTracker
- LockActivity.kt
- GaugeTile
- attributes
- SeriesCore
- unprompted — Direction Protocol
- MediaSettingsActivity
- SeriesCoreTest
- Organizer
- attributes
- mediaCall
- Candidate
- .parse
- file
- DownloadsCore
- TraktCore
- DownloadActivity
- body
- build.yml
- TitleActivity
- .enabled
- MediaText.kt
- DownloadsActivity.kt
- The Unprompted Manifesto & Banned Patterns
- .lp
- Architecture
- DownloadsCoreTest
- 1. Curated Tinted Palettes (Zero Neon Slop)
- Aurel: a home media server on an Android phone
- Test
- Workflow
- Trakt
- LinearLayout
- Changelog
- unprompted-a11y — Contrast, Keyboard & Human Affordances
- unprompted-copywriting — Direct Prose & Interface Copy
- unprompted-ui — Interface Composition, Motion & Web Vitals
- StorageCoreTest.kt
- LibraryIndexTest.kt
- JsonFile.kt
- Config
- LibraryFilesTest
- JobsTest.kt
- Scrobbler.kt
- HttpBindTest.kt
- 1. Comment hygiene: delete what restates the code (`W-04`)
- unprompted-mobile — Responsive Reflow & Touch Ergonomics
- contact_links
- MobileActivity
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
- LibraryIndex
- MediaNotices
- .dp
- build-all.sh script
- on
- UpdaterTest
- MediaRoutes
- State
- Test
- .volumes
- Metrics.kt
- ParserCorpusTest
- LibraryAddon
- Filter
- .place
- Action
- .ok
- NetworkCallback
- LibraryTest.kt
- .setChecked
- Verdict
- token-tools.sh

## God Nodes (most connected - your core abstractions)
1. `Icon` - 112 edges
2. `MobileUi` - 71 edges
3. `Tracker` - 58 edges
4. `StremioCore` - 48 edges
5. `Config` - 46 edges
6. `TitleActivity` - 41 edges
7. `mediaCall()` - 36 edges
8. `Stremio` - 36 edges
9. `Alpine` - 35 edges
10. `DownloadsActivity` - 34 edges

## Surprising Connections (you probably didn't know these)
- `Media` --references--> `DownloadGuard`  [INFERRED]
  AGENTS.md → app/src/main/java/com/aurel/home/DownloadGuard.kt
- `Media` --references--> `DownloadsActivity`  [INFERRED]
  AGENTS.md → app/src/main/java/com/aurel/home/DownloadsActivity.kt
- `Media` --references--> `DownloadsCore`  [INFERRED]
  AGENTS.md → app/src/main/java/com/aurel/home/DownloadsCore.kt
- `Media` --references--> `HoldCore`  [INFERRED]
  AGENTS.md → app/src/main/java/com/aurel/home/HoldCore.kt
- `Media` --references--> `LibraryActivity`  [INFERRED]
  AGENTS.md → app/src/main/java/com/aurel/home/LibraryActivity.kt

## Import Cycles
- None detected.

## Communities (135 total, 59 thin omitted)

### Community 0 - "Icon"
Cohesion: 0.02
Nodes (89): Icon, Alert, Apps, Battery, Bell, Bolt, Bookmark, Calendar (+81 more)

### Community 1 - "DownloadsActivity"
Cohesion: 0.19
Nodes (3): DownloadsActivity, Row, background()

### Community 2 - ".put"
Cohesion: 0.09
Nodes (7): KeystoreSealer, SecretEnvelope, Sealer, SecretStore, SecretEnvelopeTest, Sealer, JceSealer

### Community 4 - "DiscoverActivity"
Cohesion: 0.06
Nodes (15): DiscoverActivity, TextWatcher, DiscoverCore, Era, ANY, NEW, NOUGHTS, OLDER (+7 more)

### Community 5 - "OrganizerCore"
Cohesion: 0.27
Nodes (4): OrganizerCore, Identity, Library, Plan

### Community 9 - "MobileUi.kt"
Cohesion: 0.04
Nodes (18): CardKind, Elevated, Filled, Outlined, Haptic, Confirm, Reject, Tick (+10 more)

### Community 11 - "StremioCore"
Cohesion: 0.05
Nodes (18): online(), Stremio, Addon, CatalogRef, HttpError, StreamResult, Subtitle, StremioCore (+10 more)

### Community 12 - "StorageCoreTest"
Cohesion: 0.17
Nodes (3): StorageCore, VolumeCandidate, StorageCoreTest

### Community 13 - "MediaEngine.kt"
Cohesion: 0.05
Nodes (30): DownloadGuard, HoldCore, Limits, discard(), diskFine(), follow(), giveUp(), host() (+22 more)

### Community 14 - "AppsActivity"
Cohesion: 0.15
Nodes (3): AppDef, AppsActivity, Card

### Community 15 - "Uri"
Cohesion: 0.07
Nodes (13): LocaleCore, extension(), isSubtitle(), isVideo(), Marker, parse(), Parsed, Quality (+5 more)

### Community 17 - "MainActivity"
Cohesion: 0.07
Nodes (4): BootReceiver, MainActivity, stateOf(), UpdateJobService

### Community 18 - "Media"
Cohesion: 0.12
Nodes (3): Media, MovieCore, TrackerRulesTest

### Community 21 - "steps"
Cohesion: 0.09
Nodes (27): needs, permissions, runs-on, steps, runs-on, steps, AUREL_KEY_ALIAS, AUREL_KEY_PASSWORD (+19 more)

### Community 22 - "SeriesTracker"
Cohesion: 0.19
Nodes (3): SeriesTracker, Coverage, Job

### Community 23 - "MobileUi"
Cohesion: 0.14
Nodes (4): MobileUi, ListRow, Segmented, SwitchRow

### Community 24 - "Banner"
Cohesion: 0.21
Nodes (9): Banner, Pill, UiText, Tone, Error, Neutral, Primary, Success (+1 more)

### Community 26 - "Daemon"
Cohesion: 0.09
Nodes (11): Setsid, Stat, LogRing, Supervisor, Daemon, State, BACKOFF, RUNNING (+3 more)

### Community 28 - "AddonPool.kt"
Cohesion: 0.09
Nodes (9): all(), answer(), ask(), failed(), Health, health(), Kept, rested() (+1 more)

### Community 33 - "Apps"
Cohesion: 0.18
Nodes (3): Apps, statusFor(), AppsTest

### Community 34 - "Downloads.kt"
Cohesion: 0.21
Nodes (12): AddResult, ariaItem(), ariaSnapshot(), ClientInfo, Details, details(), FileEntry, installed() (+4 more)

### Community 35 - "TypeStyle"
Cohesion: 0.09
Nodes (16): Palette, Shape, Space, TypeStyle, BodyLarge, BodyMedium, BodySmall, DisplaySmall (+8 more)

### Community 36 - "MovieTracker"
Cohesion: 0.15
Nodes (3): MovieTracker, Have, Outcome

### Community 37 - "LockActivity.kt"
Cohesion: 0.05
Nodes (6): AppLock, ActivityLifecycleCallbacks, AppLockCore, LockActivity, AuthenticationCallback, AppLockCoreTest

### Community 38 - "GaugeTile"
Cohesion: 0.09
Nodes (6): GaugeTile, AdaptiveGrid, FlowLayout, LinearProgress, M3Switch, RingGauge

### Community 39 - "attributes"
Cohesion: 0.12
Nodes (16): description, label, options, placeholder, render, value, body, attributes (+8 more)

### Community 40 - "SeriesCore"
Cohesion: 0.11
Nodes (18): SeriesCore, CalendarEntry, Episode, Monitor, ALL, FIRST, FUTURE, MISSING (+10 more)

### Community 41 - "unprompted — Direction Protocol"
Cohesion: 0.12
Nodes (15): Access — A-01 to A-12, Audit split, Check status and verdict, Direction — D-01 to D-12, Direction report, Evidence — E-01 to E-11, Motion & Media — M-01 to M-10, Structure — S-01 to S-12 (+7 more)

### Community 44 - "Organizer"
Cohesion: 0.17
Nodes (4): Organizer, Resolved, Result, Tracked

### Community 45 - "attributes"
Cohesion: 0.13
Nodes (14): description, label, placeholder, render, value, body, attributes, id (+6 more)

### Community 47 - "Candidate"
Cohesion: 0.25
Nodes (3): Candidate, OrganizerCoreTest, FakeLib

### Community 48 - ".parse"
Cohesion: 0.22
Nodes (5): BackupCore, Addon, Restored, ImportCore, BackupCoreTest

### Community 50 - "DownloadsCore"
Cohesion: 0.08
Nodes (24): DownloadsCore, AddOptions, Item, Kind, HTTP, TORRENT, LinkType, FTP (+16 more)

### Community 51 - "TraktCore"
Cohesion: 0.17
Nodes (9): TraktCore, Act, PAUSE, START, STOP, Play, Playing, Shelf (+1 more)

### Community 52 - "DownloadActivity"
Cohesion: 0.13
Nodes (4): DownloadActivity, SwitchHolder, holdText(), LinearMeter

### Community 53 - "body"
Cohesion: 0.17
Nodes (11): label, placeholder, body, attributes, id, type, validations, description (+3 more)

### Community 54 - "build.yml"
Cohesion: 0.14
Nodes (7): concurrency, cancel-in-progress, group, env, ABIS, NDK_VERSION, name

### Community 55 - "TitleActivity"
Cohesion: 0.20
Nodes (5): lastText(), statusIcon(), utcDay(), sizeText(), TitleActivity

### Community 57 - "MediaText.kt"
Cohesion: 0.13
Nodes (5): episodeCode(), openTitle(), partOf(), requestState(), onCreate()

### Community 59 - "The Unprompted Manifesto & Banned Patterns"
Cohesion: 0.18
Nodes (10): 1. Color & Surface Bans, 2. Layout & Structural Bans, 3. Typography & Hierarchy Bans, 4. Motion & Interaction Bans, 5. Copywriting, Microcopy & Placeholder Bans, Pre-Delivery Self-Check (5 Questions), Strictly Banned Content Habits, Strictly Banned Phrases (+2 more)

### Community 60 - ".lp"
Cohesion: 0.19
Nodes (3): Sheet, OnPreDrawListener, Motion

### Community 61 - "Architecture"
Cohesion: 0.10
Nodes (10): Architecture, Aurel agent standards, Checks, AppUpdatesCore, UpdateInfo, Tmdb, TmdbCore, Hit (+2 more)

### Community 63 - "1. Curated Tinted Palettes (Zero Neon Slop)"
Cohesion: 0.20
Nodes (9): 1. Curated Tinted Palettes (Zero Neon Slop), 2. Curated Font Pairings, 3. Fluid Optical Type Scale (`clamp()`), 4. Concentric Border Radius & Hairline Discipline, Direction A — Warm Editorial Paper (Light), Direction B — Architectural Obsidian (Dark), Direction C — Swiss Mineral & Forest (Light), Direction D — Industrial Cobalt & Stone (Light) (+1 more)

### Community 64 - "Aurel: a home media server on an Android phone"
Cohesion: 0.18
Nodes (9): Aurel: a home media server on an Android phone, Building, Credits and license, Modules and what they cost, Updates, What it does, Downloaded at run time, Test data (+1 more)

### Community 67 - "Workflow"
Cohesion: 0.22
Nodes (8): Built-in art-directed archetypes, Glass / blur direction, Step 1: Anchor domain & audience (never invent in a vacuum), Step 2: Write `DESIGN.md` at the project root, Step 3: Verify contrast math (`A-01`, `E-03`), Step 4: Emit matching CSS variables, unprompted-direction — Art-Directed Archetypes & `DESIGN.md` Engine, Workflow

### Community 69 - "LinearLayout"
Cohesion: 0.18
Nodes (4): pickTitle(), Field, GroupLayout, FrameLayout

### Community 70 - "Changelog"
Cohesion: 0.13
Nodes (13): 1.0.0, 1.0.1, 1.10.0, 1.11.0, 1.1.0, 1.2.0, 1.3.0, 1.4.0 (+5 more)

### Community 71 - "unprompted-a11y — Contrast, Keyboard & Human Affordances"
Cohesion: 0.25
Nodes (7): 1. Measured contrast floors (`A-01`, `E-03`), 2. Keyboard, focus & landmarks (`A-02`, `A-03`, `A-04`), 3. Accessible names, forms & non-color states (`A-05`, `A-06`, `A-07`), 4. Touch, preference, media & reflow (`A-08`, `A-09`, `A-10`, `A-11`, `A-12`), 5. Evidence to attach (`E-03`, `E-04`, `E-05`), Required thresholds (WCAG 2.2), unprompted-a11y — Contrast, Keyboard & Human Affordances

### Community 72 - "unprompted-copywriting — Direct Prose & Interface Copy"
Cohesion: 0.25
Nodes (7): 1. Headlines & value claims (`W-01`, `W-02`), 2. Eliminate LLM sentence fingerprints (`W-04`, `W-06`), 3. Microcopy, controls & error states (`W-03`, `W-05`, `W-07`, `W-08`, `S-12`, `A-07`), 4. Voice consistency & localization (`W-09`, `W-10`), Never invent numbers or quotes (`W-02`), State mechanism + concrete outcome, unprompted-copywriting — Direct Prose & Interface Copy

### Community 73 - "unprompted-ui — Interface Composition, Motion & Web Vitals"
Cohesion: 0.25
Nodes (7): 1. Check direction first (`D-01`), 2. Spatial composition & anti-template choreography (`S-01`, `S-02`, `S-03`, `S-04`), 3. Surface, border & chromatic restraint (`D-02`, `D-06`, `D-07`, `D-09`, `D-11`, `M-03`), 4. Typographic mechanics (`D-03`, `D-04`, `S-08`), 5. Tactile controls, motion & Core Web Vitals (`M-01…M-10`, `E-08`), Replace predictable blocks, unprompted-ui — Interface Composition, Motion & Web Vitals

### Community 76 - "JsonFile.kt"
Cohesion: 0.28
Nodes (4): array(), drop(), JsonFile, objects()

### Community 77 - "Config"
Cohesion: 0.21
Nodes (4): Config, AppLocale, attachBaseContext(), UpdateReceiver

### Community 80 - "Scrobbler.kt"
Cohesion: 0.17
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

### Community 85 - "MobileActivity"
Cohesion: 0.19
Nodes (3): MobileActivity, TraktActivity, TraktCallbackActivity

### Community 87 - "MediaUi.kt"
Cohesion: 0.20
Nodes (6): chooseMonitor(), logBox(), poster(), posterGrid(), Posters, text()

### Community 88 - "Notes for Claude Code (Aurel)"
Cohesion: 0.33
Nodes (5): graphify, Notes for Claude Code (Aurel), Releases, Token-efficiency workflow (permanent), Working here

### Community 89 - "Layouts & Micro-Interactions Reference"
Cohesion: 0.40
Nodes (4): 1. Pattern: Full-Bleed Art-Directed Hero (`DESIGN.md` Driven), 2. Pattern: Workspace-First or Structured Table (Instead of 3 Feature Cards), 3. Machined Tactile Buttons, Keycaps & Spring Choreography, Layouts & Micro-Interactions Reference

### Community 90 - "LibraryActivity"
Cohesion: 0.14
Nodes (4): LibraryActivity, TextWatcher, statusText(), GridItem

### Community 91 - "Updater.kt"
Cohesion: 0.19
Nodes (18): allowedNetwork(), autoDownload(), check(), fail(), fetch(), install(), installed(), installLatest() (+10 more)

### Community 92 - "Contributing"
Cohesion: 0.50
Nodes (3): Before a pull request, Contributing, Development setup

### Community 93 - "setup-dev.sh"
Cohesion: 0.67
Nodes (3): fetch(), JAVA_HOME, setup-dev.sh script

### Community 94 - "MediaDirs"
Cohesion: 0.15
Nodes (3): MediaDirs, MediaFoldersCore, DiskLibrary

### Community 103 - "MediaFolders"
Cohesion: 0.16
Nodes (6): MediaFolders, Kind, DL_MOVIES, DL_SHOWS, MOVIES, SHOWS

### Community 104 - "FeedbackCore"
Cohesion: 0.20
Nodes (5): FeedbackCore, Device, QualityCore, Suggestion, QualityFeedbackTest

### Community 105 - "LibraryIndex"
Cohesion: 0.15
Nodes (3): Library, LibraryIndex, Item

### Community 107 - ".dp"
Cohesion: 0.18
Nodes (8): ButtonKind, Danger, DangerText, Filled, Outlined, Text, Tonal, UiButton

### Community 108 - "build-all.sh script"
Cohesion: 0.33
Nodes (4): build-all.sh script, build-ffmpeg.sh script, fetch(), build-proot.sh script

### Community 109 - "on"
Cohesion: 0.40
Nodes (5): on, pull_request, push, workflow_dispatch, branches

### Community 112 - "MediaRoutes"
Cohesion: 0.26
Nodes (3): jsonArray(), Told, MediaRoutes

### Community 114 - "State"
Cohesion: 0.18
Nodes (9): State, ACTIVE, CHECKING, COMPLETE, ERROR, METADATA, PAUSED, SEEDING (+1 more)

### Community 121 - "Filter"
Cohesion: 0.29
Nodes (6): Filter, ACTIVE, ALL, DONE, FAILED, PAUSED

### Community 123 - "Action"
Cohesion: 0.25
Nodes (8): Action, DUPLICATE, EXISTS, IMPORT, LOWER, REVIEW, SAMPLE, UPGRADE

### Community 132 - "Verdict"
Cohesion: 0.40
Nodes (5): Verdict, ERROR, MISSING, OK, STALLED

## Knowledge Gaps
- **194 isolated node(s):** `PATH`, `DEFAULT`, `NEWEST`, `OLDEST`, `NAME` (+189 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 592 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **59 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **Why does `Media` connect `Media` to `DownloadsActivity`, `OrganizerCore`, `Tracker`, `MediaEngine.kt`, `MainActivity`, `SeriesTracker`, `MovieTracker`, `SeriesCore`, `MediaSettingsActivity`, `SeriesCoreTest`, `Organizer`, `mediaCall`, `DownloadsCore`, `DownloadActivity`, `TitleActivity`, `Architecture`, `LibraryActivity`, `Updater.kt`, `MediaDirs`, `MediaFolders`, `MediaRoutes`, `ParserCorpusTest`, `LibraryAddon`?**
  _High betweenness centrality (0.153) - this node is a cross-community bridge._
- **Are the 2 inferred relationships involving `MobileUi` (e.g. with `Architecture` and `.onCreate()`) actually correct?**
  _`MobileUi` has 2 INFERRED edges - model-reasoned connections that need verification._
- **What connects `PATH`, `DEFAULT`, `NEWEST` to the rest of the system?**
  _194 weakly-connected nodes found - possible documentation gaps or missing edges._
- **Should `Icon` be split into smaller, more focused modules?**
  _Cohesion score 0.02247191011235955 - nodes in this community are weakly interconnected._
- **Why does `Config` connect `Config` to `.put`, `DiscoverActivity`, `.servers`, `Paths`, `Tracker`, `StremioCore`, `MediaEngine.kt`, `AppsActivity`, `MainActivity`, `ServerService`, `ServerWidget.kt`, `LockActivity.kt`, `MediaSettingsActivity`, `Organizer`, `file`, `.enabled`, `MediaText.kt`, `Trakt`, `Scrobbler.kt`, `MobileActivity`, `LibraryActivity`, `Updater.kt`, `MediaFolders`, `MediaNotices`, `.drawHead`?**
  _High betweenness centrality (0.120) - this node is a cross-community bridge._
- **Are the 21 inferred relationships involving `Config` (e.g. with `.dnsServers()` and `.onReceive()`) actually correct?**
  _`Config` has 21 INFERRED edges - model-reasoned connections that need verification._
- **Should `.put` be split into smaller, more focused modules?**
  _Cohesion score 0.08985200845665962 - nodes in this community are weakly interconnected._