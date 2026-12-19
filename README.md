# WristSync Timer *(Working Title)*

An open-source, free, ad-free, cross-device Android and Wear OS timer and alarm app that mirrors state between a phone and a watch using the **Wear OS Data Layer API**.

> **Status:** Early development (Milestone 1). See [`PLAN.md`](PLAN.md) for the full architecture and roadmap, and [`AGENTS.md`](AGENTS.md) for developer and dependency-management guidelines.

## Roadmap
- **v1:** Timers (saved presets + ad-hoc timers), simultaneous phone/watch ringing, custom `.mp3` sound sync, Wear OS Tile / Complication / Ongoing Activity chip, phone lock screen & notification controls, reboot recovery.
- **v2:** Alarms with per-alarm configurable snooze (default 10 minutes) and watch-side viewing.
- **v3:** Stopwatch.

## Architecture & Modules

| Module | Description | `minSdk` | `targetSdk` |
| :--- | :--- | :---: | :---: |
| **`:shared`** | Shared Kotlin models, Room entities/DAOs, Data Layer payloads, and conflict-resolution logic (LWW + Terminal-State Wins + fresh UUIDs on Restart). | `28` | `36` |
| **`:app`** | Phone app (Jetpack Compose, Material 3). Single source of truth for presets, alarms, and custom `.mp3` ringtones. | `28` | `36` |
| **`:wear`** | Wear OS app (Wear Compose), Tile, Watch Face Complication, Ongoing Activity chip, and ad-hoc timer launcher. | `30` | `35` |

## Key Design Details
- **Offline-first sync:** Uses `MessageClient` for fast live actions and `DataClient` (`setUrgent()`) for reliable state reconciliation. If disconnected when a timer finishes, both devices ring locally.
- **Audio & alerts:** Looping alerts routed via `AudioAttributes.USAGE_ALARM` to bypass silent/DND modes, with reboot and clock-change recovery.
- **Privacy & autonomy:** No accounts, no cloud, no ads, and no analytics. Custom sounds stay in private app storage (`filesDir/sounds/`).

## Local Development Setup

### Prerequisites
- Android Studio (latest stable)
- JDK 21
- Paired Android phone + Wear OS watch (or paired emulators)

### Building & Signing
1. Clone the repository and open it in Android Studio.
2. Allow Gradle to sync using the Version Catalog in `gradle/libs.versions.toml`.
3. **Important:** Both `:app` and `:wear` **must** share the exact same `applicationId` (currently placeholder `com.dev.wristsynctimer`) and be signed with the **same keystore** for Wear OS Data Layer syncing to work. Debug builds on the same machine share `~/.android/debug.keystore` automatically.
4. Build and test from the command line:
   ```bash
   ./gradlew :shared:testDebugUnitTest :app:testDebugUnitTest :wear:testDebugUnitTest :app:assembleDebug :wear:assembleDebug