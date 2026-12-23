# WristSync Timer — Maintenance & Updating Guide

Because **WristSync Timer** is offline, ad-free, and distributed via GitHub Releases rather than the Google Play Store, it has a minimal security surface and no artificial update deadlines. Use this guide to keep the project healthy without unnecessary busywork.

## 1. Update Cadence

* **Routine maintenance:** Plan for **once or twice a year** when you aren't actively adding features—primarily to keep the project building cleanly in newer versions of Android Studio and to pick up OS-level fixes.
* **Skip micro-releases:** If the app works reliably on your phone and watch, there is no need to cut a new APK just because a dependency bumped from `1.9.0` to `1.9.1`.

## 2. When to Actually Cut a New Release

Cut a patch release (e.g., `v1.0.1`, `v1.0.2`) only when one of these triggers occurs:

* **A major Android or Wear OS update lands on your devices:** Annual OS upgrades (typically in the fall) are the most common cause of changes to notification rules, foreground services, exact alarms, home screen widgets, or Android 16+ Live Updates.
* **Wear OS surfaces or sync act up:** A watch OS or Google Play Services update affects the Wear OS Tile, Watch Face Complication, Ongoing Activity, or Data Layer handoff.
* **A real bug or security fix:** Rare for an offline app with no network stack, but worth shipping if a core library patches a crash or vulnerability.
* **Annual "anti-bit-rot" refresh:** Once a year, bump `compileSdk`/`targetSdk`, AGP, Kotlin, KSP, and dependencies together so the project never falls so far behind that upgrading becomes painful.

## 3. Packages to Watch

Focus your attention on the packages that interact directly with OS surfaces and hardware:

| Priority | Packages | Why They Matter |
| :--- | :--- | :--- |
| **High** | `play-services-wearable` | Controls phone ↔ watch Data Layer sync and `.mp3` `Asset` transfers. |
| **High** | Wear OS libraries (`androidx.wear.compose` Material 3 & Foundation, `tiles`, `protolayout`, `watchface-complications-data-source-ktx`, `wear-ongoing`) | Wear OS APIs evolve faster than standard Android and frequently fix watch-specific bugs. |
| **High** | `compileSdk` / `targetSdk` (`:app`, `:wear`, and `:shared` lint/testOptions) & `androidx.core` (`core-ktx`, `core-splashscreen`) | Governs notifications, exact alarms, home screen widget compatibility, and Android 16+ Live Updates behavior. |
| **Medium** | AGP, Kotlin, KSP (Room compiler in `:shared`), Gradle Wrapper, Compose BOM, Room, `androidx.lifecycle` / `androidx.activity` | Keeps builds fast, Room codegen compatible, lint clean, and Android Studio compatible. |
| **Low** | `kotlinx-coroutines`, `kotlinx.serialization`, JUnit, Robolectric, `androidx.test` / Espresso | Very stable; let these ride along during your annual refresh. |

## 4. Configured Automation Workflow

GitHub tracks dependency updates in the background without forcing you to publish a release every time:

1. **Monthly Dependabot (`.github/dependabot.yml`):** Runs monthly (09:00 `America/Chicago`, up to 5 open PRs per ecosystem) for both `gradle` and `github-actions`:
   * `gradle` updates are grouped into 5 PR groups: `wear-os`, `androidx-and-compose`, `kotlin-and-kotlinx`, `android-gradle-plugin`, and `testing` (minor/patch updates are grouped for all except `android-gradle-plugin`, which groups all update types; major updates for the other groups open separately).
   * `github-actions` updates are grouped into a single `github-actions` PR.
2. **GitHub Actions CI (`.github/workflows/ci.yml`):** Runs on every push and pull request to `main`, executing unit tests across `:shared`, `:app`, and `:wear` plus debug APK builds (`:app:assembleDebug` and `:wear:assembleDebug`, uploaded as `debug-apks` for 7 days). CI does **not** currently run `lintDebug` or signed R8 release builds (because `keystore.properties` is gitignored)—verify those locally before cutting a release.
3. **Batch your releases:** Merging green Dependabot PRs into `main` does not require publishing an APK. Let updates accumulate and only cut a new GitHub Release when you hit one of the triggers in Section 2.

## 5. Quick Release Checklist

When you are ready to ship an updated version:

1. **Bump version & update version assertions:**
   * Increment `WRISTSYNC_VERSION_CODE` (integer) and update `WRISTSYNC_VERSION_NAME` (e.g., `1.0.1`) in `gradle.properties`. Both `:app` and `:wear` read from this single source of truth.
   * Update the hardcoded `VERSION_CODE` and `VERSION_NAME` assertions in both unit tests (otherwise Step 2 and CI will fail):
     * `app/src/test/java/com/dev/wristsynctimer/ui/presets/PresetsScreenVersionFooterTest.kt`
     * `wear/src/test/java/com/dev/wristsynctimer/presentation/ui/WatchVersionFooterTest.kt`
   * Optionally update the example release APK filenames in `README.md`.
2. **Verify signing, tests, lint, and signed R8 builds:**
   * Confirm `keystore.properties` is present in the project root with the same release keystore for `:app` and `:wear` (required for Wear OS Data Layer sync). Without it, `assembleRelease` still succeeds but silently outputs unsigned APKs (`*-unsigned.apk`).
   * Run tests, release builds, and lint across all three modules (on Windows PowerShell, use `.\gradlew.bat`):
     ```bash
     ./gradlew :shared:testDebugUnitTest :app:testDebugUnitTest :wear:testDebugUnitTest :app:assembleRelease :wear:assembleRelease :shared:lintDebug :app:lintDebug :wear:lintDebug
     ```
   * Confirm signed `app/build/outputs/apk/release/app-release.apk` and `wear/build/outputs/apk/release/wear-release.apk` (not `*-unsigned.apk`) were produced.
3. **Smoke-test on physical devices:**
   * Install both release APKs over your existing installs:
     ```bash
     adb -s <PHONE_SERIAL> install -r app/build/outputs/apk/release/app-release.apk
     adb -s <WATCH_SERIAL> install -r wear/build/outputs/apk/release/wear-release.apk
     ```
   * Confirm the new version appears in the phone **Presets** tab footer (`WristSync Timer vX.Y.Z (N)`) and the watch **Timers** page footer (`vX.Y.Z (N)`).
   * Start a short timer with a custom `.mp3` sound and verify:
     * Phone ↔ watch sync and custom sound playback.
     * Phone surfaces: home screen widget, lock screen countdown/ringing overlay, and Android 16+ Live Updates status bar chip.
     * Watch surfaces: Wear OS Tile, Watch Face Complication, Ongoing Activity chip, and ringing screen.
   * Dismiss from one device and confirm both silence cleanly.
4. **Backup R8 mapping files:** Save `app/build/outputs/mapping/release/mapping.txt` and `wear/build/outputs/mapping/release/mapping.txt` in your keystore backup folder labeled with the new version.
5. **Tag and publish:**
   ```bash
   git add gradle.properties app/src/test/java/com/dev/wristsynctimer/ui/presets/PresetsScreenVersionFooterTest.kt wear/src/test/java/com/dev/wristsynctimer/presentation/ui/WatchVersionFooterTest.kt
   # Include README.md above if you updated its example APK filenames.
   git commit -m "Bump version to vX.Y.Z"
   git push origin main
   git tag -a vX.Y.Z -m "WristSync Timer vX.Y.Z"
   git push origin vX.Y.Z
   ```
   Attach the renamed APKs (`WristSyncTimer-phone-vX.Y.Z.apk` and `WristSyncTimer-wear-vX.Y.Z.apk`) to the new GitHub Release.
