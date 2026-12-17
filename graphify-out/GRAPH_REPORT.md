# Graph Report - Aurel2  (2026-12-17)

## Corpus Check
- 128 files · ~99,554 words
- Verdict: corpus is large enough that graph structure adds value.
- Unclassified: 35 file(s) not represented in the graph (top: .patch 12, .xml 10, (none) 4)
- WARNING: 35 of 163 files seen (21%) have no supported extractor and are missing from this graph entirely. It may look complete while representing only part of the codebase.

## Summary
- 2079 nodes · 4756 edges · 105 communities (60 shown, 45 thin omitted)
- Extraction: 96% EXTRACTED · 4% INFERRED · 0% AMBIGUOUS · INFERRED: 177 edges (avg confidence: 0.86)
- Token cost: 0 input · 0 output

## Graph Freshness
- Built from commit: `f20d905e`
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
- LibraryIndex
- AppUpdatesCore
- MobileUi.kt
- Http
- StremioCore
- StorageCoreTest
- Torrent
- AppsActivity
- LocaleCore
- Alpine
- MainActivity
- MediaEngine
- ServerService
- ThermalCoreTest
- steps
- AppDef
- MobileUi
- .text
- Stremio
- Daemon
- Tar
- LinkType
- AlpineTrustCoreTest
- Test
- .route
- Icons.kt
- Updater.kt
- Downloads.kt
- TypeStyle
- AppLock.kt
- LockActivity.kt
- UiWidgets.kt
- attributes
- SeriesTracker
- unprompted — Direction Protocol
- AppLockCore
- LinearLayout
- onCreate
- attributes
- AppLock
- ListRow
- NetworkCore
- DownloadsCore
- Palette
- DownloadActivity
- body
- build.yml
- TitleActivity
- Config
- OrganizerActivity.kt
- DownloadsActivity.kt
- The Unprompted Manifesto & Banned Patterns
- .dp
- .snackbar
- DownloadsCoreTest
- 1. Curated Tinted Palettes (Zero Neon Slop)
- Aurel: a home media server on an Android phone
- ioexception
- GaugeTile
- Workflow
- AppUpdatesCoreTest
- ModuleResources
- Changelog
- unprompted-a11y — Contrast, Keyboard & Human Affordances
- unprompted-copywriting — Direct Prose & Interface Copy
- unprompted-ui — Interface Composition, Motion & Web Vitals
- .matches
- Http.kt
- LinearProgress
- SeriesActivity
- JobsTest.kt
- .onReceive
- Haptic
- 1. Comment hygiene: delete what restates the code (`W-04`)
- unprompted-mobile — Responsive Reflow & Touch Ergonomics
- contact_links
- Device.kt
- AddonsActivity
- MediaUi.kt
- Notes for Claude Code (Aurel)
- Layouts & Micro-Interactions Reference
- LibraryActivity
- Test
- Contributing
- setup-dev.sh
- OciTest.kt
- .build
- .claude/CLAUDE.md
- dev.sh script
- UpdaterTest
- Architecture

## God Nodes (most connected - your core abstractions)
1. `Icon` - 108 edges
2. `MobileUi` - 69 edges
3. `SeriesTracker` - 56 edges
4. `Alpine` - 41 edges
5. `MediaEngine` - 40 edges
6. `AppDef` - 39 edges
7. `StremioCore` - 35 edges
8. `AppsActivity` - 35 edges
9. `DownloadsActivity` - 34 edges
10. `MainActivity` - 31 edges

## Surprising Connections (you probably didn't know these)
- `Media` --references--> `LibraryActivity`  [INFERRED]
  AGENTS.md → app/src/main/java/com/aurel/home/LibraryActivity.kt
- `Media` --references--> `SeriesActivity`  [INFERRED]
  AGENTS.md → app/src/main/java/com/aurel/home/SeriesActivity.kt
- `Media` --references--> `SeriesCore`  [INFERRED]
  AGENTS.md → app/src/main/java/com/aurel/home/SeriesCore.kt
- `Media` --references--> `SeriesTracker`  [INFERRED]
  AGENTS.md → app/src/main/java/com/aurel/home/SeriesTracker.kt
- `Media` --references--> `SeriesCoreTest`  [INFERRED]
  AGENTS.md → app/src/test/java/com/aurel/home/SeriesCoreTest.kt

## Import Cycles
- None detected.

## Communities (105 total, 45 thin omitted)

### Community 0 - "Icon"
Cohesion: 0.02
Nodes (90): Icon, Alert, Apps, Battery, Bell, Bolt, Bookmark, Calendar (+82 more)

### Community 1 - "DownloadsActivity"
Cohesion: 0.17
Nodes (3): DownloadsActivity, Row, background()

### Community 2 - "SecretStore.kt"
Cohesion: 0.09
Nodes (7): KeystoreSealer, SecretEnvelope, Sealer, SecretStore, SecretEnvelopeTest, Sealer, JceSealer

### Community 3 - "AppArchive.kt"
Cohesion: 0.08
Nodes (6): AppArchive, Root, SimpleFileVisitor, ModuleConnection, AppArchiveTest, ModuleConnectionCoreTest

### Community 5 - "OrganizerCore"
Cohesion: 0.08
Nodes (21): load(), Result, save(), stateJson(), Tracked, OrganizerCore, Action, DUPLICATE (+13 more)

### Community 6 - "MediaNameCore.kt"
Cohesion: 0.06
Nodes (17): DnsConfig, LibraryDeleteCore, extension(), isSubtitle(), isVideo(), Marker, parse(), Parsed (+9 more)

### Community 7 - "LibraryIndex"
Cohesion: 0.07
Nodes (6): FileServe, LibraryAddon, LibraryIndex, Item, MediaHost, LibraryIndexTest

### Community 8 - "AppUpdatesCore"
Cohesion: 0.15
Nodes (3): AppUpdatesCore, ParsedVersion, UpdateInfo

### Community 9 - "MobileUi.kt"
Cohesion: 0.05
Nodes (6): AppLocale, attachBaseContext(), Bars, AccessibilityDelegate, AnimatorListenerAdapter, onCreate()

### Community 10 - "Http"
Cohesion: 0.14
Nodes (3): Http, HttpBindTest, HttpLeaseTest

### Community 11 - "StremioCore"
Cohesion: 0.15
Nodes (9): StremioCore, Catalog, Manifest, Meta, MetaPreview, Prefs, Resource, Stream (+1 more)

### Community 12 - "StorageCoreTest"
Cohesion: 0.07
Nodes (6): Storage, Volume, StorageCore, VolumeCandidate, AppsTest, StorageCoreTest

### Community 13 - "Torrent"
Cohesion: 0.15
Nodes (6): Aria2, QBittorrent, Torrent, TorrentClient, TorrentClients, TorrentFile

### Community 14 - "AppsActivity"
Cohesion: 0.13
Nodes (3): AppsActivity, Card, OnQueryTextListener

### Community 16 - "Alpine"
Cohesion: 0.14
Nodes (3): Alpine, Paths, editDns()

### Community 18 - "MediaEngine"
Cohesion: 0.18
Nodes (3): Media, MediaEngine, ApiError

### Community 21 - "steps"
Cohesion: 0.09
Nodes (27): needs, permissions, runs-on, steps, runs-on, steps, AUREL_KEY_ALIAS, AUREL_KEY_PASSWORD (+19 more)

### Community 22 - "AppDef"
Cohesion: 0.19
Nodes (3): AppDef, ServiceDef, UpdateSpec

### Community 24 - ".text"
Cohesion: 0.20
Nodes (9): Banner, Pill, UiText, Tone, Error, Neutral, Primary, Success (+1 more)

### Community 25 - "Stremio"
Cohesion: 0.14
Nodes (5): Stremio, Addon, CatalogRef, StreamResult, Subtitle

### Community 26 - "Daemon"
Cohesion: 0.09
Nodes (11): Setsid, Stat, LogRing, Supervisor, Daemon, State, BACKOFF, RUNNING (+3 more)

### Community 27 - "Tar"
Cohesion: 0.22
Nodes (3): OutputStream, Tar, NullOutput

### Community 28 - "LinkType"
Cohesion: 0.18
Nodes (9): LinkType, FTP, HTTP, INFO_HASH, INVALID, MAGNET, METALINK_URL, SFTP (+1 more)

### Community 33 - "Updater.kt"
Cohesion: 0.15
Nodes (3): check(), json(), set

### Community 34 - "Downloads.kt"
Cohesion: 0.21
Nodes (12): AddResult, ariaItem(), ariaSnapshot(), ClientInfo, Details, details(), FileEntry, installed() (+4 more)

### Community 35 - "TypeStyle"
Cohesion: 0.12
Nodes (15): Shape, Space, TypeStyle, BodyLarge, BodyMedium, BodySmall, DisplaySmall, HeadlineMedium (+7 more)

### Community 38 - "UiWidgets.kt"
Cohesion: 0.15
Nodes (4): AdaptiveGrid, FlowLayout, M3Switch, Motion

### Community 39 - "attributes"
Cohesion: 0.12
Nodes (16): description, label, options, placeholder, render, value, body, attributes (+8 more)

### Community 40 - "SeriesTracker"
Cohesion: 0.06
Nodes (26): SeriesCore, CalendarEntry, Episode, Monitor, ALL, FIRST, FUTURE, MISSING (+18 more)

### Community 41 - "unprompted — Direction Protocol"
Cohesion: 0.12
Nodes (15): Access — A-01 to A-12, Audit split, Check status and verdict, Direction — D-01 to D-12, Direction report, Evidence — E-01 to E-11, Motion & Media — M-01 to M-10, Structure — S-01 to S-12 (+7 more)

### Community 43 - "LinearLayout"
Cohesion: 0.18
Nodes (5): CardKind, Elevated, Filled, Outlined, GroupLayout

### Community 44 - "onCreate"
Cohesion: 0.32
Nodes (10): bind(), languageName(), lockLabel(), lockValue(), onCreate(), onResumeUnlocked(), removePin(), setPin() (+2 more)

### Community 45 - "attributes"
Cohesion: 0.13
Nodes (14): description, label, placeholder, render, value, body, attributes, id (+6 more)

### Community 47 - "ListRow"
Cohesion: 0.14
Nodes (6): ListRow, SwitchRow, Trailing, Chevron, External, None

### Community 50 - "DownloadsCore"
Cohesion: 0.07
Nodes (30): DownloadsCore, AddOptions, Filter, ACTIVE, ALL, DONE, FAILED, PAUSED (+22 more)

### Community 52 - "DownloadActivity"
Cohesion: 0.19
Nodes (3): DownloadActivity, SwitchHolder, LinearMeter

### Community 53 - "body"
Cohesion: 0.17
Nodes (11): label, placeholder, body, attributes, id, type, validations, description (+3 more)

### Community 54 - "build.yml"
Cohesion: 0.09
Nodes (16): concurrency, cancel-in-progress, group, env, ABIS, NDK_VERSION, name, on (+8 more)

### Community 56 - "Config"
Cohesion: 0.17
Nodes (4): Apps, Config, Services, Spec

### Community 59 - "The Unprompted Manifesto & Banned Patterns"
Cohesion: 0.18
Nodes (10): 1. Color & Surface Bans, 2. Layout & Structural Bans, 3. Typography & Hierarchy Bans, 4. Motion & Interaction Bans, 5. Copywriting, Microcopy & Placeholder Bans, Pre-Delivery Self-Check (5 Questions), Strictly Banned Content Habits, Strictly Banned Phrases (+2 more)

### Community 60 - ".dp"
Cohesion: 0.14
Nodes (11): poster(), posterGrid(), ButtonKind, Danger, DangerText, Filled, Outlined, Text (+3 more)

### Community 63 - "1. Curated Tinted Palettes (Zero Neon Slop)"
Cohesion: 0.20
Nodes (9): 1. Curated Tinted Palettes (Zero Neon Slop), 2. Curated Font Pairings, 3. Fluid Optical Type Scale (`clamp()`), 4. Concentric Border Radius & Hairline Discipline, Direction A — Warm Editorial Paper (Light), Direction B — Architectural Obsidian (Dark), Direction C — Swiss Mineral & Forest (Light), Direction D — Industrial Cobalt & Stone (Light) (+1 more)

### Community 64 - "Aurel: a home media server on an Android phone"
Cohesion: 0.20
Nodes (8): Aurel: a home media server on an Android phone, Building, Credits and license, Modules and what they cost, What it does, Downloaded at run time, Test data, Third-party components

### Community 66 - "GaugeTile"
Cohesion: 0.20
Nodes (4): Field, GaugeTile, FrameLayout, RingGauge

### Community 67 - "Workflow"
Cohesion: 0.22
Nodes (8): Built-in art-directed archetypes, Glass / blur direction, Step 1: Anchor domain & audience (never invent in a vacuum), Step 2: Write `DESIGN.md` at the project root, Step 3: Verify contrast math (`A-01`, `E-03`), Step 4: Emit matching CSS variables, unprompted-direction — Art-Directed Archetypes & `DESIGN.md` Engine, Workflow

### Community 70 - "Changelog"
Cohesion: 0.22
Nodes (7): 1.0.0, 1.0.1, 1.1.0, 1.2.0, 1.3.0, 1.4.0, Changelog

### Community 71 - "unprompted-a11y — Contrast, Keyboard & Human Affordances"
Cohesion: 0.25
Nodes (7): 1. Measured contrast floors (`A-01`, `E-03`), 2. Keyboard, focus & landmarks (`A-02`, `A-03`, `A-04`), 3. Accessible names, forms & non-color states (`A-05`, `A-06`, `A-07`), 4. Touch, preference, media & reflow (`A-08`, `A-09`, `A-10`, `A-11`, `A-12`), 5. Evidence to attach (`E-03`, `E-04`, `E-05`), Required thresholds (WCAG 2.2), unprompted-a11y — Contrast, Keyboard & Human Affordances

### Community 72 - "unprompted-copywriting — Direct Prose & Interface Copy"
Cohesion: 0.25
Nodes (7): 1. Headlines & value claims (`W-01`, `W-02`), 2. Eliminate LLM sentence fingerprints (`W-04`, `W-06`), 3. Microcopy, controls & error states (`W-03`, `W-05`, `W-07`, `W-08`, `S-12`, `A-07`), 4. Voice consistency & localization (`W-09`, `W-10`), Never invent numbers or quotes (`W-02`), State mechanism + concrete outcome, unprompted-copywriting — Direct Prose & Interface Copy

### Community 73 - "unprompted-ui — Interface Composition, Motion & Web Vitals"
Cohesion: 0.25
Nodes (7): 1. Check direction first (`D-01`), 2. Spatial composition & anti-template choreography (`S-01`, `S-02`, `S-03`, `S-04`), 3. Surface, border & chromatic restraint (`D-02`, `D-06`, `D-07`, `D-09`, `D-11`, `M-03`), 4. Typographic mechanics (`D-03`, `D-04`, `S-08`), 5. Tactile controls, motion & Core Web Vitals (`M-01…M-10`, `E-08`), Replace predictable blocks, unprompted-ui — Interface Composition, Motion & Web Vitals

### Community 81 - "Haptic"
Cohesion: 0.33
Nodes (6): Haptic, Confirm, Reject, Tick, ToggleOff, ToggleOn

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

### Community 92 - "Contributing"
Cohesion: 0.50
Nodes (3): Before a pull request, Contributing, Development setup

### Community 93 - "setup-dev.sh"
Cohesion: 0.67
Nodes (3): fetch(), JAVA_HOME, setup-dev.sh script

### Community 103 - "Architecture"
Cohesion: 0.50
Nodes (3): Architecture, Aurel agent standards, Checks

## Knowledge Gaps
- **177 isolated node(s):** `ALL`, `FUTURE`, `MISSING`, `FIRST`, `NONE` (+172 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 521 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **45 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **Why does `Media` connect `MediaEngine` to `DownloadsActivity`, `OrganizerCore`, `MediaNameCore.kt`, `Architecture`, `LibraryIndex`, `SeriesTracker`, `Torrent`, `SeriesActivity`, `DownloadsCore`, `DownloadActivity`, `LibraryActivity`, `.route`?**
  _High betweenness centrality (0.114) - this node is a cross-community bridge._
- **Are the 2 inferred relationships involving `MobileUi` (e.g. with `Architecture` and `.onCreate()`) actually correct?**
  _`MobileUi` has 2 INFERRED edges - model-reasoned connections that need verification._
- **What connects `ALL`, `FUTURE`, `MISSING` to the rest of the system?**
  _177 weakly-connected nodes found - possible documentation gaps or missing edges._
- **Should `Icon` be split into smaller, more focused modules?**
  _Cohesion score 0.022222222222222223 - nodes in this community are weakly interconnected._
- **Why does `MobileUi` connect `MobileUi` to `GaugeTile`, `DiscoverActivity`, `Architecture`, `MobileUi.kt`, `LinearLayout`, `AppsActivity`, `ListRow`, `MainActivity`, `Palette`, `DownloadActivity`, `.text`, `.dp`, `.snackbar`?**
  _High betweenness centrality (0.097) - this node is a cross-community bridge._
- **Are the 2 inferred relationships involving `SeriesTracker` (e.g. with `Media` and `MediaEngine`) actually correct?**
  _`SeriesTracker` has 2 INFERRED edges - model-reasoned connections that need verification._
- **Should `SecretStore.kt` be split into smaller, more focused modules?**
  _Cohesion score 0.08879492600422834 - nodes in this community are weakly interconnected._