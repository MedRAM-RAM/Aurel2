# Notes for Claude Code (Aurel)

Read AGENTS.md first.

## Releases
- `.github/workflows/build.yml` runs the unit tests and lint, builds the signed arm64 APK and publishes a pre-release
  `v<versionName>` (asset `aurel-<version>-arm64-v8a.apk` + `.sha256`) on pushes to `main`, `ccr-*`,
  `claude/**` and `feature/**`. The in-app updater only looks at `v*` tags and that asset name.
- Always bump `versionCode` and `versionName` in `app/build.gradle.kts` before a build, and replace
  `RELEASE_NOTES.md` with `What's new in <version>` and only that version's changes.
- After pushing, wait for the run, check it succeeded and give the user
  https://github.com/MedRAM-RAM/Aurel/releases and the APK size.
- Signing: secrets `AUREL_KEYSTORE_BASE64`, `AUREL_KEYSTORE_PASSWORD`, `AUREL_KEY_ALIAS`,
  `AUREL_KEY_PASSWORD`; without them the public `app/debug.keystore` signs the build. Never commit a
  real key (the repository is public).

## Working here
- Kotlin only. Compile and test: `./gradlew :app:testDebugUnitTest` (set `sdk.dir` in `local.properties`).
- UI: native screens only (Discover, Title, Library, Downloads, Apps, Settings, Overview). No web dashboard.
- Credit stays: based on Homedroid by Sudipta Goswami, GPL-3.0.

## graphify

This project has a knowledge graph at graphify-out/ with god nodes, community structure, and cross-file relationships.

Rules:
- When graphify-out/graph.json exists, use the graph before your first grep, search or source-file read for a codebase question, and put this rule in every subagent prompt that explores code. For a precise structural lookup, run a terse `file:line` command — `graphify def NAME`, `graphify callers NAME` / `graphify callees NAME` (add `--depth 3` for callers of callers), `graphify chain FROM TO`, `graphify importers FILE`, `graphify tests NAME`, or `graphify outline FILE`; `callers` already cross-checks with rg, so do not grep again to confirm. Use `graphify query "<question>"` for a broad question about how a feature spans files. Read raw files only for the lines these commands point to. Use `graphify path "<A>" "<B>"` for relationships and `graphify explain "<concept>"` for focused concepts. When the answer is under a Markdown heading, `graphify section "<heading>"` prints that section's text, so the .md need not be opened. These return a scoped subgraph, usually much smaller than GRAPH_REPORT.md or raw grep output.
- If graphify-out/wiki/index.md exists, use it for broad navigation instead of raw source browsing.
- Read graphify-out/GRAPH_REPORT.md only for broad architecture review or when query/path/explain do not surface enough context.
- After modifying code, run `graphify update .` to keep the graph current (AST-only, no API cost).
- A committed graphify-out/graph.json is rewritten whole on every build, so a large diff to it in a pull request is expected. Do not flag it as churn or suggest skipping the graph rebuild or its hooks.
