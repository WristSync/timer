# WristSync Timer — Roadmap & Feature Ideas

This document tracks candidate features and improvements for future releases of **WristSync Timer** following **v1.0.0**.

> **Scope Note:** Alarm clock functionality is intentionally kept out of scope for WristSync Timer and reserved for a separate future app (**WristSync Alarm**) under the WristSync umbrella. **Stopwatch** remains in scope for WristSync Timer as a future enhancement.

> **Architecture Note:** v1.0.0 uses Room schema `v1` (`WristSyncDatabase`, with exported schemas in `:shared`) and does not yet have a dedicated Settings screen. Features that add persisted fields will introduce explicit Room migrations alongside backward-compatible defaults in `SyncPayloads` (so phone and watch handle version skew cleanly during updates). Global preferences should remain phone-authored (`:app`) and sync to `:wear` via `DataClient`.

---

## High-Priority Candidates (v1.1.0)
*Lean, everyday wins with a relatively small implementation footprint.*

- [ ] **Quick "+1 min" / "+5 min" buttons:** Add time on the fly without stopping and recreating a timer.
  - **State behavior:** Running timers shift `endTimeEpochMs`; paused timers increment `remainingMs`; ringing timers silence immediately on both devices and resume running for the added time (`RINGING -> RUNNING` on the same `timerId`). Keep `originalDurationMs` unchanged so **Restart** still re-runs the preset's original duration (clamping progress at 100%).
  - **Surfaces:** Phone active timer card, home screen widget, `RingingLockScreenOverlay`, active/ringing notifications (e.g., `+1 min` within Android's 3-action limit), and Watch active/ringing screens.
  - **Sync (`:shared`):** Add an idempotent `ADD_TIME` `TimerActionPayload` carrying the absolute resulting `endTimeEpochMs` / `remainingMs` (rather than a relative delta, preventing double-adds on retry) and reschedule `ExactAlarmHelper` on both devices. *No Room schema migration required.*
- [ ] **Overtime (count-up) after `00:00`:** Once a timer finishes and starts ringing, display elapsed overtime (e.g., `-00:15`, `-00:42`) so you can see how long ago it went off.
  - **Data & recovery (`:shared`):** Preserve `endTimeEpochMs` when entering `RINGING` (currently cleared in `LocalTimerController.onTimerExpired`) so phone and watch compute identical overtime (`now - endTimeEpochMs`)—including timers that expired while powered off during reboot recovery. *No Room schema migration required.*
  - **Surfaces:** Phone active card, `RingingLockScreenOverlay`, home screen widget, ringing notification (counting up from `endTimeEpochMs`), Watch ringing/active screens, and Watch Complication / Ongoing Activity where supported.
- [ ] **Per-timer target device (Watch only / Phone only / Both):** Choose which device rings/vibrates for a given timer or preset (e.g., silent wrist-only tap in meetings or late at night).
  - **Visibility vs. alerting:** Continue syncing live countdowns and remote Stop/Restart controls on *both* devices, while only triggering `RingingService` (audio, vibration, and full-screen overlay) on the targeted device(s); show a quiet visual finished/ringing state on the non-ringing device.
  - **Disconnected edge case:** Define handling when the sole target device is disconnected (e.g., strictly honor the target with a subtle "Watch disconnected" notice when starting, or offer an optional local-fallback safeguard).
  - **Schema & sync (`:shared`):** *Medium footprint*—requires a Room migration (`v1 -> v2`) adding `alertTarget` (default `BOTH`) to `TimerPresetEntity` and `ActiveTimerEntity`, backward-compatible defaults in `SyncPayloads`, and device-target badges/selectors in preset/ad-hoc UIs.

---

## Timer Controls
- [ ] **Chained / Multi-step timers:** Link steps in sequence (e.g., `25m Focus -> 5m Break`, or `10m Bake -> 5m Rest`) with a short non-blocking chime/haptic between steps and a full looping ring at the end.
  - **Controls & modes:** Support auto-advance (immediately starting the next step) and an optional manual-advance mode ("tap to start next step"), showing step progress (e.g., `Step 2 of 4 · Break`) with Skip Step, Pause, and Restart Sequence controls across phone and watch.
  - **Offline & reboot safety (`:shared`):** Model ordered steps with deterministic auto-advance boundaries so either device can advance locally if disconnected mid-chain, and `BootAndTimeReceiver` can fast-forward across completed intermediate steps and ring if the final step already elapsed.
- [ ] **Auto-repeat toggle:** Automatically restart a timer after it finishes—useful for recurring intervals like stretching, watering, or flipping food.
  - **Behavior & limits:** Play a brief non-looping chime/haptic burst at each cycle boundary and immediately begin the next cycle, with optional finite cycle count (e.g., `3x`) vs. continuous (`∞`) and a visible cycle indicator (`Cycle 2` / `2 of 5`) across cards, notifications, and watch.
  - **Sync safety (`:shared`):** Advance cycle count and `endTimeEpochMs` on the *same* `timerId` rather than generating new UUIDs per cycle so `DISMISSED` / `CANCELLED` tombstones reliably stop repeating timers across devices after an offline disconnect.
- [ ] **Cross-device Stopwatch:** Add a synced stopwatch mode alongside timers with Start, Pause/Resume, Lap recording, and Reset mirrored between phone and watch.
  - **State & sync (`:shared`):** Persist wall-clock start anchor, accumulated elapsed duration, lap timestamps, and status in Room (via a dedicated schema migration) and sync over new Data Layer paths (e.g., `/stopwatch/action` and `/stopwatch/state`) using deterministic LWW / reset conflict resolution so elapsed time stays accurate across disconnects and device reboots.
  - **Surfaces:** Dedicated Stopwatch tab on `:app` (with scrollable lap list, split deltas, and a live count-up notification / Android 16 Live Update while running) and a Wear OS Stopwatch view + Ongoing Activity chip on `:wear`.

---

## Smart Ringing & Audio
- [ ] **Auto-silence timeout:** Automatically stop looping audio, vibration, and the `RingingAudioController` wake lock after a configurable duration (e.g., `Never`, `1m`, `2m`, `5m`, `10m`) to prevent battery drain if a timer goes off unattended.
  - **Post-timeout UX:** Stop `RingingService`, but leave a quiet "Finished / Missed at HH:MM" notification (or silenced finished state with Restart/Dismiss) so an unattended timer does not vanish silently. Reset the timeout countdown when a newer overlapping timer starts ringing.
  - **Sync:** Global phone setting synced to `:wear` via `DataClient` so both devices auto-silence consistently even when disconnected.
- [ ] **Custom watch vibration patterns:** Assign distinct haptic patterns per preset (e.g., *Standard*, *Double Tap*, *Triple Pulse*, *Heartbeat*, *Long Wave*, *Off*) to identify which timer finished without looking at the watch.
  - **Implementation (`:shared`):** Replace the single hardcoded waveform in `RingingAudioController` with a curated pattern registry (using amplitude envelopes where `vibrator.hasAmplitudeControl()` is available, with optional phone support and in-editor haptic preview on `:app`).
  - **Schema & sync:** Room migration adding `vibrationPatternId` (default `STANDARD`) to `TimerPresetEntity` and `ActiveTimerEntity`, synced via `SyncPayloads`.
- [ ] **Volume ramp-up (crescendo):** Start alarm audio softly and fade up smoothly over a configurable window (e.g., `Off`, `5s`, `10s`, `15s`, `30s`) instead of jumping straight to full volume.
  - **Implementation (`:shared`):** Ramp `MediaPlayer.setVolume(...)` along a perceptual/logarithmic curve inside `RingingAudioController` without mutating system `AudioManager.STREAM_ALARM` volume, avoiding stuck system volume if the service is killed. Sync setting from `:app` to `:wear`.
- [ ] **Vibrate-only / Silent audio option (and Watch Theater/Bedtime respect):** Allow specific presets or ad-hoc timers to alert with haptics only (no speaker audio) for quiet spaces like offices, libraries, or nurseries—complementing per-timer target device.
  - **Audio & system-mode behavior (`:shared`, `:wear`):** Skip `MediaPlayer` playback inside `RingingAudioController` while retaining looping vibration and visual ringing overlays. Optionally add a synced Wear OS setting to respect Watch Theater/Bedtime mode (suppressing speaker audio and/or full-screen wake-ups when active).
  - **Schema & sync:** Room migration adding an audio-mode field (e.g., `SOUND_AND_VIBRATE` default vs. `VIBRATE_ONLY`) to `TimerPresetEntity` and `ActiveTimerEntity`, with backward-compatible defaults in `SyncPayloads`.
- [ ] **Hardware button silence/dismiss:** Stop or silence a ringing timer using physical buttons—especially handy when hands are wet, messy, or busy while cooking or working out.
  - **Phone (`:app`):** Intercept Volume Up / Volume Down key events (`onKeyDown` / `dispatchKeyEvent`) while `RingingLockScreenOverlay` is active (plus a `MediaSession` fallback when the screen is off) to immediately stop/silence ringing and mirror dismissal to `:wear`.
  - **Watch (`:wear`):** Support physical stem/side button presses (`KEYCODE_STEM_1`–`KEYCODE_STEM_3` where exposed by OEM hardware) on `WatchRingingScreen` as an alternate Stop trigger alongside touchscreen controls, respecting Wear OS system-reserved buttons.

---

## Wear OS Experience
- [ ] **Wear OS Ambient Mode (`AmbientAware`) for active timers:** Keep an active countdown glanceable on a dimmed watch screen while cooking or timing intervals instead of dropping back to the watch face.
  - **Implementation (`:wear`):** Wire `AmbientAware` / `AmbientLifecycleObserver` (`androidx.wear.compose.foundation`) into `MainActivity` and `WatchActiveTimersPage` while at least one timer is `RUNNING`, switching to a pure-black, burn-in-safe layout that updates once per minute (pausing sub-second ticks and animations to conserve OLED battery).
- [ ] **Recent timers on Watch:** Mirror the phone's Recent Timers section to `:wear` so recently completed ad-hoc or preset timers can be re-launched from the wrist in one tap.
  - **Implementation (`:shared`, `:wear`):** Reuse the existing `ActiveTimerDao.observeRecentTimers()` query in `:shared` (already backed by retained tombstones synced over `/timer/state`)—requiring *no Room schema migration*—and surface a compact Recent section on `WatchActiveTimersPage` or `WatchAdHocLauncherScreen` with one-tap replay.
- [ ] **Adaptive / Active-Timers Wear OS Tile:** Surface live running and ringing timers directly in the Wear OS Tile carousel with quick Pause/Resume and Stop controls, avoiding an extra tap into the app.
  - **Implementation (`:wear`):** Either add a dedicated Active Timers Tile or make `TimerPresetsTileService` adaptive—rendering live countdowns via `protolayout-expression` dynamic time expressions (ticking smoothly without waking the Tile service) plus quick actions when timers are active, and falling back to starred presets when idle. Trigger automatic refreshes through `WearSurfaceRefresher` on state changes.

---

## Organization & Power-User Extras
- [ ] **Color-coded presets or tags:** Add color accents and optional categories/tags (e.g., Kitchen, Laundry, Work) to make scanning the phone preset list, home screen widget, and Wear OS Tile faster.
  - **Theming & surfaces:** Store a small curated palette of semantic color token IDs (rather than raw hex values) so accents adapt cleanly across Material 3 Light/Dark themes on phone, Wear Compose Material 3, home screen widget rows, and `TimerPresetsTileService` ProtoLayout cards; expose category filter chips on the phone Presets screen while keeping watch browsing compact.
  - **Schema & sync:** Room migration adding nullable `colorToken` and `category` columns to `TimerPresetEntity` (optionally copied onto `ActiveTimerEntity` for active-card tinting).
- [ ] **Preset sorting & drag-to-reorder:** Let users arrange presets in a custom manual order or switch between sort modes (starred first, manual order, duration, alphabetical, or recently used) as preset libraries grow.
  - **Implementation & sync (`:shared`, `:app`, `:wear`):** Room migration adding a `sortOrder` column to `TimerPresetEntity` (defaulting to current alphabetical order), drag-to-reorder handles on the phone Presets screen (`:app`), and syncing `sortOrder` over `/presets/snapshot` so `WatchPresetsPage` and `TimerTilePresetSelector` preserve the exact same ordering.
- [ ] **Export / Import presets (JSON backup):** Export presets and app settings via Android's Storage Access Framework (`CreateDocument` / `OpenDocument` — offline, zero storage permissions) for easy backup and restore when switching devices.
  - **Custom `.mp3` handling:** Support a versioned JSON backup (gracefully falling back to the default alarm sound on import if a referenced `soundId`/`sha256` is missing, with a clear import summary), plus an optional self-contained `.zip` archive bundling `backup.json` and `filesDir/sounds/*.mp3`.
  - **Import flow:** Support *Merge* vs. *Replace* import modes, validate schema version, and trigger `PhonePresetSyncController` to push restored presets and sounds to `:wear`.
- [ ] **Android App Shortcuts & Quick Settings Tile:** Long-press the phone app icon or tap a Quick Settings tile to launch top starred presets without opening the full app.
  - **App Shortcuts:** Publish up to 4 dynamic shortcuts via `ShortcutManagerCompat` mirroring starred presets (plus a static "New Timer" shortcut and optional pinned home-screen preset shortcuts) that start timers directly and sync to the watch.
  - **Quick Settings Tile (`:app`):** Show the next active/ringing countdown in the tile subtitle when timers are active, or launch a starred preset / compact preset picker when idle (using `startActivityAndCollapse(PendingIntent)` on API 34+ where UI launch is needed, and refreshing via `TileService.requestListeningState()`).
- [ ] **Sync status indicator & manual "Sync Now" button:** Display live watch connection state and last-synced timestamp alongside a manual **Sync Now** / **Re-sync Custom Sounds** action in Phone Settings (plus a compact status indicator on Watch).
  - **Implementation (`:shared`, `:app`, `:wear`):** Observe peer reachability via `CapabilityClient` for `SyncContracts.CAPABILITY_NODE` (`wristsync_timer_node`) and expose an on-demand snapshot + sound-asset reconciliation trigger through `TimerSyncEngine` and `PhonePresetSyncController` to recover quickly from stalled Bluetooth/Data Layer sessions without ADB.
- [ ] **Android `SET_TIMER` / `SHOW_TIMERS` intent support:** Register standard `android.provider.AlarmClock` intent filters (`ACTION_SET_TIMER`, `ACTION_SHOW_TIMERS`, `ACTION_DISMISS_TIMER`) in `:app`'s `AndroidManifest.xml` so voice assistants, launchers, and automation tools (Tasker, Modes & Routines) can launch WristSync timers that automatically mirror to the watch.
  - **Validation & behavior (`:app`):** Validate incoming extras (`EXTRA_LENGTH`, `EXTRA_MESSAGE`, `EXTRA_SKIP_UI`), reject malformed or non-positive durations, support headless starts via `LocalTimerController` when `EXTRA_SKIP_UI = true`, and keep internal extras isolated from external callers.

---

## Release & Distribution
- [ ] **Google Play Store & release automation:** Prepare WristSync Timer for optional Google Play Store distribution alongside GitHub Releases, following the checklist in [PLAY_STORE_GUIDE.md](PLAY_STORE_GUIDE.md).
  - **Packaging & compliance:** Finalize the permanent `applicationId` before the first Play Console upload, derive distinct `versionCode` values for `:app` and `:wear` from `WRISTSYNC_VERSION_CODE`, add a repo-hosted `PRIVACY.md` (offline / zero data collected), build signed `.aab` bundles with Play App Signing, prepare phone and `1:1` Wear OS store assets, and optionally automate tagged GitHub Release APK builds via GitHub Actions.

---

## Future Umbrella Projects
- **WristSync Alarm:** A dedicated cross-device alarm clock app sharing the same Wear OS Data Layer sync architecture, `USAGE_ALARM` ringing engine, custom `.mp3` transfer, and Material 3 / Wear OS design language, while keeping WristSync Timer focused and lightweight.
