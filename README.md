![CI](https://github.com/WristSync/timer/actions/workflows/ci.yml/badge.svg)
# WristSync Timer

An open-source, ad-free, cross-device timer app for Android and Wear OS with real-time Wear OS Data Layer sync.

## Features

- **Real-Time Phone & Watch Sync:** Start, pause, resume, restart, and dismiss timers from either device. Offline changes reconcile automatically on reconnect (Terminal-State Wins), and active timers survive device reboots.
- **Simultaneous Ringing & Atomic Stop:** Both devices ring together using `USAGE_ALARM` audio (cutting through Do Not Disturb). Dismissing on one device silences both immediately, including **Stop all** for back-to-back ringing timers.
- **Presets & Custom `.mp3` Sounds:** Create and star presets on your phone, import custom `.mp3` ringtones with in-app play/pause previews, and sync them automatically to Wear OS via Data Layer `Asset` transfer.
- **Android Phone Surfaces:**
   - Scrollable home screen widget with live countdowns and quick controls.
   - Expanded lock screen countdown card and full-screen ringing overlay.
   - Android 16 (API 36+) Live Updates status bar countdown chip.
   - One-tap permission banners for Notifications, Exact Alarms, and Full-Screen Intents.
- **Wear OS Surfaces:**
   - Quick-launch Tile for starred presets.
   - Watch Face Complication with live countdown and `00:00` alert shortcut when ringing.
   - Ongoing Activity chip for one-tap return to active or ringing timers.
- **Lean Release Builds:** R8 code and resource shrinking enabled (~3.8 MB phone APK, ~4.0 MB watch APK), with built-in version footers on both devices for easy troubleshooting.

## Installation

Download the latest release APKs from the **[Releases](../../releases)** page. Both APKs are signed with the same release certificate so Wear OS Data Layer sync works out of the box.

1. **Phone (Android 9 / API 28+):**
   Install `WristSyncTimer-phone-v1.0.0.apk` on your phone, open the app, and grant the prompted permissions (Notifications, Exact Alarms, and Full-Screen Intent).
2. **Watch (Wear OS 3 / API 30+):**
   Install `WristSyncTimer-wear-v1.0.0.apk` via ADB or your preferred Wear OS sideloading tool, then accept the notification prompt on first launch:
   ```bash
   adb -s <WATCH_SERIAL> install WristSyncTimer-wear-v1.0.0.apk
   ```

## Architecture

WristSync Timer uses a three-module Gradle structure with manual dependency injection (`AppContainer`), Room persistence, `kotlinx.serialization`, and Wear OS Data Layer sync:

- `:shared` — Domain models, sync payloads, Room entities/DAOs, and reconciliation logic.
- `:app` — Android phone app (Jetpack Compose, AppWidget, Live Updates, foreground ringing service).
- `:wear` — Wear OS app (Wear Compose Material 3, Tile, Watch Face Complication, Ongoing Activity).

## Building from Source

### Requirements
- Android Studio (latest stable)
- JDK 17+
- Android SDK (compileSdk / targetSdk as configured in Gradle)

### Debug Builds & Tests
```bash
./gradlew :shared:testDebugUnitTest :app:testDebugUnitTest :wear:testDebugUnitTest
./gradlew :app:assembleDebug :wear:assembleDebug
```

### Signed Release Builds
Wear OS Data Layer communication requires `:app` and `:wear` to share the same signing certificate. Create a `keystore.properties` file in the project root (gitignored):

```properties
storeFile=path/to/your-release.jks
storePassword=your_store_password
keyAlias=your_key_alias
keyPassword=your_key_password
```

Then build both R8-shrunk release APKs:
```bash
./gradlew :app:assembleRelease :wear:assembleRelease
```

App versioning is centralized in `gradle.properties` (`WRISTSYNC_VERSION_CODE` and `WRISTSYNC_VERSION_NAME`).

## About This Project

Built with AI assistance and tested on physical Android and Wear OS hardware (198 passing unit tests across `:shared`, `:app`, and `:wear`). Created primarily for personal use and shared in case it's useful to others—issues and pull requests are welcome on a best-effort basis.

## License

Licensed under the [MIT License](LICENSE).