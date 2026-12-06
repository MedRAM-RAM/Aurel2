# Contributing

Bug reports from real phones help most: include the phone model, Android version and the service's
log (dashboard → Logs).

## Development setup

1. JDK 21, the Android SDK and NDK (`ANDROID_NDK_HOME`).
2. `native/build-all.sh arm64-v8a` builds proot and ffmpeg into `app/src/main/jniLibs/` (ignored by git).
3. `./gradlew assembleDebug`, then install the APK on an ARM64 phone.

`adb forward tcp:8800 tcp:8800` makes the dashboard reachable on your computer.

## Before a pull request

- `./gradlew testDebugUnitTest lintDebug`
- `node --test tests/*.test.cjs`
- Read AGENTS.md. Code is GPL-3.0; contributions are accepted under the same license.
