# WristSync Timer — Maintenance & Updating Guide

Because **WristSync Timer** is offline, ad-free, and distributed via GitHub Releases rather than the Google Play Store, it has a minimal security surface and no artificial update deadlines. Use this guide to keep the project healthy without unnecessary busywork.

## 1. Update Cadence

* **Routine maintenance:** Plan for **once or twice a year** when you aren't actively adding features—primarily to keep the project building cleanly in newer versions of Android Studio and to pick up OS-level fixes.
* **Skip micro-releases:** If the app works reliably on your phone and watch, there is no need to cut a new APK just because a dependency bumped from `1.9.0` to `1.9.1`.

## 2. When to Actually Cut a New Release

Cut a patch release (e.g., `v1.0.1`, `v1.0.2`) only when one of these triggers occurs:

* **A major Android or Wear OS update lands on your devices:** Annual OS upgrades (typically in the fall) are the most common cause of changes to notification rules, foreground services, exact alarms, or Android 16+ Live Updates.
* **Wear OS surfaces or sync act up:** A watch OS or Google Play Services update affects the Wear OS Tile, Watch Face Complication, Ongoing Activity, or Data Layer handoff.
* **A real bug or security fix:** Rare for an offline app with no network stack, but worth shipping if a core library patches a crash or vulnerability.
* **Annual "anti-bit-rot" refresh:** Once a year, bump `compileSdk`/`targetSdk`, AGP, Kotlin, and dependencies together so the project never falls so far behind that upgrading becomes painful.

## 3. Packages to Watch

Focus your attention on the packages that interact directly with OS surfaces and hardware:

| Priority | Packages | Why They Matter |
| :--- | :--- | :--- |
| **High** | `play-services-wearable` | Controls phone ↔ watch Data Layer sync and `Asset` transfers. |
| **High** | Wear OS libraries (`wear-compose-material3`, `tiles`, `protolayout`, `watchface-complications`, `wear-ongoing`) | Wear OS APIs evolve faster than standard Android and frequently fix watch-specific bugs. |
| **High** | `compileSdk` / `targetSdk` & `androidx.core` | Governs notifications, exact alarms, and Android 16+ Live Updates behavior. |
| **Medium** | AGP, Kotlin, Gradle Wrapper, Compose BOM, Room | Keeps builds fast, lint clean, and Android Studio compatible. |
| **Low** | `kotlinx.serialization`, JUnit, Robolectric | Very stable; let these ride along during your annual refresh. |

## 4. Recommended Automation Workflow

Let GitHub track dependency updates in the background without forcing you to publish a release every time:

1. **Monthly Dependabot (`.github/dependabot.yml`):** Check `gradle` dependencies once a month and group minor/patch updates into a single pull request.
2. **GitHub Actions CI:** Automatically run unit tests (`:shared`, `:app`, `:wear`) and `lintDebug` on every push and pull request. If a monthly Dependabot PR is green, you can merge it in one click.
3. **Batch your releases:** Merging dependency bumps into `main` does not require publishing an APK. Let updates accumulate and only cut a new GitHub Release when you hit one of the triggers in Section 2.

## 5. Quick Release Checklist

When you are ready to ship an updated version:

1. **Bump version in `gradle.properties`:** Increment `WRISTSYNC_VERSION_CODE` (integer) and update `WRISTSYNC_VERSION_NAME` (e.g., `1.0.1`). Both `:app` and `:wear` read from this single source of truth.
2. **Verify tests, lint, and signed R8 builds:**
   ```bash
   ./gradlew :shared:testDebugUnitTest :app:testDebugUnitTest :wear:testDebugUnitTest :app:assembleRelease :wear:assembleRelease :app:lintDebug :wear:lintDebug
   ```
3. **Smoke-test on physical devices:**
   * Install both release APKs over your existing installs using `adb -s <SERIAL> install -r ...`.
   * Confirm the new version number appears in the phone **Presets** footer and the watch main list footer.
   * Start a short timer with a custom `.mp3` sound, verify sync + widget/complication/Live Update surfaces, and dismiss from one device to confirm both silence cleanly.
4. **Backup R8 mapping files:** Save `app/build/outputs/mapping/release/mapping.txt` and `wear/build/outputs/mapping/release/mapping.txt` in your keystore backup folder labeled with the new version.
5. **Tag and publish:**
   ```bash
   git add gradle.properties
   git commit -m "Bump version to vX.Y.Z"
   git push origin main
   git tag -a vX.Y.Z -m "WristSync Timer vX.Y.Z"
   git push origin vX.Y.Z
   ```
   Attach the renamed APKs (`WristSyncTimer-phone-vX.Y.Z.apk` and `WristSyncTimer-wear-vX.Y.Z.apk`) to the new GitHub Release.