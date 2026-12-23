# WristSync Timer — Project Plan (`PLAN.md`)

> **Developer Guidelines:** Before generating, reviewing, or modifying any code in this repository, read and follow **`AGENTS.md`**.

## 1. Project Overview
An open-source, free, ad-free, cross-device Android timer application that mirrors state between an Android phone and a Wear OS watch via the **Wear OS Data Layer API**.

- **Placeholder App Name:** WristSync Timer *(TODO: finalize official app name before Play Store release)*
- **Placeholder `applicationId`:** `com.dev.wristsynctimer` *(TODO: finalize permanent namespace before Play Store release)*
- **Shared Identity & Signing Requirement:** `:app` and `:wear` **must** share the exact same `applicationId` and be signed with the exact same debug/release keystore. If either differs, the Wear OS Data Layer API will silently refuse to sync.
- **Primary Test Hardware:** Pixel 11 Pro XL (`:app`) and Pixel Watch 5 45mm (`:wear`).
- **Dependency Injection:** **Manual DI** via a lightweight `AppContainer` instantiated in each module's `Application` class. Do **not** add Hilt/Dagger in v1.
- **Release Roadmap:**
  - **v1 (Shipped / Baseline Scope):** Timers (presets + ad-hoc), mirrored ringing, custom `.mp3` sound sync, Watch Tile / Complication / Ongoing Activity chip, Phone home screen widget, lock screen & notification controls, Android 16 Live Updates, reboot recovery.
  - **Post-v1 Enhancements (tracked in `ROADMAP.md`):** Cross-device Stopwatch, quick `+1 min` / `+5 min` add-time actions, overtime count-up, per-timer target device, chained/auto-repeat timers, smart ringing & audio options, Wear OS enhancements, offline JSON/ZIP backup via SAF, and optional Google Play publication.
  - **Out of Scope (Separate Umbrella App):** Alarm clock functionality is intentionally excluded from WristSync Timer and reserved for a separate future app (**WristSync Alarm**) sharing the same Wear OS Data Layer architecture.
- **Distribution & Repo Hygiene:** Sideloaded first for testing; open-source (MIT), free, no ads, Play Store–ready. Keep keystores, local paths, and test audio clips out of Git (`.gitignore`).

---

## 2. Module Structure & Target SDKs

| Module | Purpose | `minSdk` | `targetSdk` | Notes |
| :--- | :--- | :---: | :---: | :--- |
| **`:shared`** | Room Entities, DAOs, Database, Data Layer path/capability constants, sync payloads, conflict-resolution logic, UUID/timestamp helpers | `28` | `36` | Android Library module; zero UI dependencies |
| **`:app`** | Phone app (Jetpack Compose, Material 3), preset CRUD, custom `.mp3` picker, foreground ringing service, lock screen & notification controls, reboot recovery | `28` | `36` | Single source of truth for presets and custom sounds |
| **`:wear`** | Wear OS app (Wear Compose), saved preset viewer, ad-hoc timer creator, active controls, Wear OS Tile (ProtoLayout), Watch Face Complication, Ongoing Activity chip, foreground ringing service, reboot recovery | `30` | `35` | No preset editing/renaming/deleting on the wrist |

*Use Gradle Version Catalogs (`gradle/libs.versions.toml`) for all dependencies across all three modules. Let Android Studio's New Project wizard generate the baseline AGP/Kotlin/Compose versions, then add Room, Wear OS, ProtoLayout (`protolayout`, `protolayout-material3`, `protolayout-expression`), `kotlinx-coroutines-guava`, and `kotlinx-serialization`.*

---

## 3. Core Decisions & Behavior (v1)

### 3.1 Ringing & Audio
- **Simultaneous alerting:** Active timers ring on **both** phone and watch simultaneously.
- **Disconnected fallback:** If devices are disconnected when a timer expires, each device automatically rings locally.
- **Audio looping & override:** Sounds loop continuously until dismissed, routed through `AudioAttributes.USAGE_ALARM` to bypass DND/silent mode and play reliably on device speakers even without headphones.
- **Overlap behavior:** If a new timer expires while another is already ringing, the newer sound replaces the currently playing sound.
- **Custom sounds:** ~30-second `.mp3` files picked from phone Ringtones via Storage Access Framework (`OpenDocument`), copied into private app storage (`filesDir/sounds/`), and synced to the watch's private `filesDir/sounds/` directory.

### 3.2 Editing Boundaries & Controls
- **Phone (`:app`):** Create, edit, rename, delete presets, assign custom `.mp3` sounds, and start/pause/resume/restart/dismiss timers.
- **Watch (`:wear`):** View saved presets, start/pause/resume/restart/dismiss active timers, and start new **ad-hoc (one-off)** timers that mirror to the phone.
- **Dismiss vs. Restart:**
  - Tapping or swiping to dismiss hides the timer immediately from both screens (no lingering "Finished" card).
  - Active and ringing timers include a **Restart** action alongside **Pause/Resume** and **Dismiss/Stop** to immediately re-run the same duration (always generating a fresh UUID).
- **Non-unique labels:** Duplicate preset/timer names (e.g., two `"Laundry"` timers running at once) are allowed with no automatic numbering. All records are uniquely identified under the hood by UUID.

### 3.3 Sync Architecture, Contracts & Conflict Resolution
- **Wear OS Data Layer Contracts (defined in `:shared`):**
  - **Capability (`res/values/wear.xml` in both `:app` and `:wear`):** `wristsync_timer_node`
  - **Paths:**
    - `/timer/action` — `MessageClient` for low-latency live actions (`START`, `PAUSE`, `RESUME`, `RESTART`, `DISMISS`).
    - `/timer/state` — `DataClient` with `.setUrgent()` for authoritative active-timer state snapshots.
    - `/presets/snapshot` — `DataClient` with `.setUrgent()` for phone-authored preset sync.
    - `/sound/asset/<soundId>` — **`DataClient` + `Asset`** for syncing ~30s `.mp3` files from `:app` to `:wear` (automatically queues and delivers on reconnect).
- **Offline Reconnection Rules (LWW + Terminal-State Wins + Fresh IDs):**
  1. **Presets & custom sounds:** Phone (`:app`) always wins (single source of truth).
  2. **New timers & Restarts:** Always generate a fresh UUID (`timerId`) so they never collide with dismissed instances.
  3. **Same `timerId` conflict:** Terminal states (`DISMISSED`, `CANCELLED`) always beat active states (`PAUSED`, `RUNNING`, `RINGING`). Otherwise, newer `updatedAtEpochMs` wins.
  4. **Tombstone retention:** Dismissed and cancelled timers are **not** immediately deleted from Room; they remain as hidden tombstones (filtered out of UI queries via `WHERE status NOT IN ('DISMISSED', 'CANCELLED')`) so they can win reconnect conflicts, and are pruned automatically after **48 hours**.

### 3.4 System Surfaces (v1)
- **Watch (`:wear`):**
  - **Wear OS Tile:** Quick swipe to launch favorite saved presets + button to start an ad-hoc timer.
  - **Watch Face Complication:** Live countdown for the next-to-finish active timer.
  - **Ongoing Activity chip:** Pinned to the bottom of the watch face while a timer is running, linking straight into active controls.
- **Phone (`:app`):**
  - **Lock screen & notification shade controls:** Live chronometer countdown (`endTimeEpochMs`) with **Pause/Resume**, **Restart**, and **Dismiss/Stop** actions.

---

## 4. Data Schemas (`:shared` / Room)

All timestamps use UTC epoch milliseconds (`Long`). Labels are never unique constraints.

> **Scope Guard:** **DO NOT** create `AlarmEntity` or `AlarmDao` (alarms belong to the separate **WristSync Alarm** app), and do not scaffold unrequested post-v1 tables (such as Stopwatch) ahead of their active milestone.

### `TimerPresetEntity` (Phone-authored, synced to Watch)
| Field | Type | Notes |
| :--- | :--- | :--- |
| `presetId` | `String` (PK) | UUID |
| `label` | `String` | Non-unique display name |
| `durationMs` | `Long` | Configured duration |
| `soundId` | `String?` | Nullable FK to `CustomSoundEntity.soundId` (null = default alarm sound) |
| `isFavorite` | `Boolean` | Surfaces in Wear OS Tile quick-launch |
| `updatedAtEpochMs` | `Long` | Last edit time |

### `ActiveTimerEntity` (Mirrored across Phone & Watch)
| Field | Type | Notes |
| :--- | :--- | :--- |
| `timerId` | `String` (PK) | Fresh UUID on every start and every Restart |
| `presetId` | `String?` | Null for ad-hoc timers |
| `label` | `String` | Non-unique display name |
| `originalDurationMs` | `Long` | Used by **Restart** action |
| `remainingMs` | `Long` | Accurate when `PAUSED` |
| `endTimeEpochMs` | `Long?` | Authoritative wall-clock target when `RUNNING` |
| `status` | `TimerStatus` | `RUNNING`, `PAUSED`, `RINGING`, `DISMISSED`, `CANCELLED` |
| `soundId` | `String?` | Custom `.mp3` reference if assigned |
| `originDevice` | `String` | `"phone"` or `"wear"` |
| `updatedAtEpochMs` | `Long` | Used for LWW conflict resolution & 48h tombstone pruning |

### `CustomSoundEntity` (Phone-authored, synced to Watch)
| Field | Type | Notes |
| :--- | :--- | :--- |
| `soundId` | `String` (PK) | UUID |
| `displayName` | `String` | Friendly name shown in sound picker |
| `localFileName` | `String` | File inside `filesDir/sounds/` (e.g., `<soundId>.mp3`) |
| `sha256` | `String` | Avoids redundant `Asset` transfers |
| `updatedAtEpochMs` | `Long` | Sync version marker |

---

## 5. Permissions, Reboot Recovery & Platform Quirks

Isolate all version-gated API checks inside dedicated helper classes (`ExactAlarmHelper`, `NotificationHelper`, `RingingService`) to keep `minSdk = 28` (`:app`) and `minSdk = 30` (`:wear`) clean:

- **Notifications (`POST_NOTIFICATIONS`):**
  - API 33+: Request runtime permission with rationale.
  - API 28–32: Auto-granted (still create notification channels).
- **Full-Screen Intent (`USE_FULL_SCREEN_INTENT`):**
  - Declare `USE_FULL_SCREEN_INTENT` in the manifest.
  - On API 34+, check `NotificationManager.canUseFullScreenIntent()` and guide the user to Settings if not granted (especially important for sideloaded builds).
- **Exact Alarms:**
  - API 33+: Declare `USE_EXACT_ALARM`.
  - API 31–32: Declare `SCHEDULE_EXACT_ALARM` and check `AlarmManager.canScheduleExactAlarms()`.
  - API 28–30: Call `setExactAndAllowWhileIdle()` directly.
- **`AlarmManager` → `RingingService` Handoff:**
  - `AlarmManager` **must** trigger a `BroadcastReceiver` (`TimerExpiredReceiver`), which starts `RingingService` via `ContextCompat.startForegroundService(...)` (do not start a `Service` directly from an `AlarmManager` `PendingIntent`).
  - Declare `RingingService` with `foregroundServiceType="systemExempted|mediaPlayback"` (using `FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED` on API 34+ when exact-alarm permission is held so Android 15+ `BOOT_COMPLETED` recovery can ring immediately, with `mediaPlayback` for API 29–33 and fallback).
  - Acquire a partial `WakeLock` while ringing and attach a full-screen intent notification on lock screen. Route audio via `AudioAttributes.USAGE_ALARM`.
- **Reboot & Clock-Change Recovery (`BootAndTimeReceiver` in both `:app` and `:wear`):**
  - Listen for `ACTION_BOOT_COMPLETED`, `ACTION_TIME_CHANGED`, and `ACTION_TIMEZONE_CHANGED`.
  - On boot: read active timers from Room; reschedule `AlarmManager` for future `endTimeEpochMs` values; **immediately trigger the `RINGING` state** for any timer that expired while the device was powered off.

---

## 6. v1 Implementation Milestones

1. **Project Skeleton & Tooling**
   - Multi-module setup (`:shared`, `:app`, `:wear`) with shared `com.dev.wristsynctimer`, Gradle Version Catalog (`libs.versions.toml`), `AppContainer` manual DI scaffolding, `.gitignore`, and `LICENSE`.
2. **`:shared` Core Logic & Tests**
   - Room Entities/DAOs/Database, Data Layer path/capability constants, serialization payloads, and unit tests for LWW + Terminal-State Wins + Tombstone pruning + fresh UUID Restart conflict resolution.
3. **Local Timer Engine (Phone & Watch independently)**
   - `ExactAlarmHelper`, `NotificationHelper`, `TimerExpiredReceiver`, `RingingService` (`USAGE_ALARM`, looping `.mp3`, overlap replacement), and `BootAndTimeReceiver` (ring immediately on boot if expired).
4. **Cross-Device Sync Layer**
   - `MessageClient` fast actions (`/timer/action`), `DataClient` (`setUrgent()`) state & preset snapshots, reconnect reconciliation, and `DataClient` + `Asset` `.mp3` sync to `filesDir/sounds/`.
5. **Phone UI (`:app`)**
   - Presets list + CRUD editor + SAF `.mp3` picker, active timers list (Start / Pause / Resume / Restart / Dismiss), lock screen & notification shade controls.
6. **Watch UI & System Surfaces (`:wear`)**
   - Saved presets viewer, ad-hoc timer launcher, active timer controls, Wear OS Tile (ProtoLayout), Watch Face Complication, and Ongoing Activity chip.
7. **On-Device Verification (Pixel 11 Pro XL + Pixel Watch 5 45mm)**
   - Verify simultaneous ringing, Bluetooth disconnect fallback, reconnect conflict & tombstone cases, sound overlap replacement, custom `.mp3` playback, reboot recovery for expired timers, and duplicate timer labels.