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
