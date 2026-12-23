# WristSync Timer — Google Play Store Transition Guide

**WristSync Timer** is currently distributed via **GitHub Releases**. Use this guide as an end-to-end checklist if you decide to publish the phone (`:app`) and Wear OS (`:wear`) apps on the Google Play Store.

> **Current Repo Status:** As of v1.0.0, WristSync Timer already satisfies Google Play's 2026 `targetSdk` baselines (`:app` targets API 36, `:wear` targets API 35) and has no network permissions or third-party tracking SDKs. Before submitting, note the **pre-submission blockers and policy caveats** called out in Sections 2 and 3 (most notably the placeholder Wear OS splash icon, `versionCode` splitting, Play App Signing continuity, and `FOREGROUND_SERVICE_MEDIA_PLAYBACK` review scrutiny).

---

## 1. Developer Account, Verification & Privacy

1. Sign in at **[play.google.com/console](https://play.google.com/console)** to check if your Google account already has an active developer profile (or search Gmail for `"Google Play Console"` / `"Google Play Developer"` for old receipts or closure notices).
2. **Registration:** If you don't have an active account, registration requires a **$25 one-time fee** and identity verification.
   * **Personal Account:**
     * Subject to Google's 12-tester closed testing requirement before Production access (see Section 5) *unless* the account was created before **November 13, 2023**.
     * **Public profile & privacy:** Google privately verifies your legal name, street address, and phone number (with government ID verification if prompted). On the public Play Store listing, Google shows your **developer name**, **country/region**, and **public support email**. Because WristSync Timer is free and non-monetized, declare **non-trader** status for EEA/UK compliance so your personal street address and phone number remain private. *(If you ever add paid features or IAPs later, full address disclosure can be triggered—use a dedicated public support/alias email from day one rather than your primary inbox.)*
   * **Organization Account:**
     * Exempt from the 12-tester rule, but requires a registered legal business and a **D-U-N-S number**. *(Note: A personal account cannot be converted into an organization account later.)*
     * **Public profile:** Verified business name, address, phone number, and support email are publicly displayed on the store listing.
3. **Allow lead time for verification:** Identity verification (Personal) can take several days, and D-U-N-S + business verification (Organization) can take up to several weeks before you can create apps or submit releases.

---

## 2. Code, Packaging & Signing Changes

Before uploading your first build to Play Console, work through these repository changes and checks:

### Identity, Name & Versioning
* [ ] **Finalize app name & permanent `applicationId`:** Per [PLAN.md](PLAN.md), both `WristSync Timer` (`app_name`) and `com.dev.wristsynctimer` are placeholders. Once published on Google Play, the `applicationId` can **never** be changed.
  * **Both modules must match:** `:app` and `:wear` **must** share the exact same `applicationId` for Wear OS Data Layer sync and Google Play packaging compliance (`WO-G7`).
  * **Minimal rename footprint:** If you switch to a permanent namespace (e.g., `io.github.wristsync.timer`), you only need to update `applicationId` in `app/build.gradle.kts` and `wear/build.gradle.kts`, plus the package assertion in `app/src/androidTest/java/com/dev/wristsynctimer/ExampleInstrumentedTest.kt`. You do **not** need to rename Kotlin packages, `namespace`, internal intent/extra strings (`TimerIntentContracts`, `TimerActionReceiver`, `WearIntentContracts`), or Wear capabilities (`wristsync_timer_node` in `wear.xml`).
  * **Migration impact:** Changing `applicationId` creates a brand-new app separate from previously sideloaded `com.dev.wristsynctimer` installs (clean break with no signature conflicts, though saved presets and custom `.mp3` files will not auto-migrate).
* [ ] **Split `versionCode` between `:app` and `:wear`:** Both modules currently read the exact same `WRISTSYNC_VERSION_CODE` from `gradle.properties`. Google Play requires every `.aab` uploaded under the same `applicationId` across *all* form factors to have a strictly unique, monotonically increasing `versionCode`.
  * *Recommended pattern:* Keep `WRISTSYNC_VERSION_CODE` in `gradle.properties` as your base release number, then derive distinct codes in Gradle:
    * `app/build.gradle.kts`: `versionCode = wristSyncVersionCode * 10 + 1` (e.g., `11`, `21`, `31`)
    * `wear/build.gradle.kts`: `versionCode = wristSyncVersionCode * 10 + 2` (e.g., `12`, `22`, `32`)
  * *UI & test impact:* The version footers (`WristSync Timer vX.Y.Z (N)` on the phone Presets tab and `vX.Y.Z (N)` on the watch Timers page) and their unit tests (`PresetsScreenVersionFooterTest`, `WatchVersionFooterTest`) read `BuildConfig.VERSION_CODE` dynamically—tests continue passing automatically, and phone/watch will show distinct build codes (e.g., `(11)` vs. `(12)`).

### Pre-Submission Codebase Fixes
* [ ] **Replace placeholder Wear OS splash icon (`WO-V15` blocker):** `wear/src/main/res/drawable/splash_icon.xml` currently renders the default Android robot vector on a white circle instead of the WristSync Timer stopwatch-sync icon (`ic_launcher_foreground.xml` / `ic_launcher_background.xml`). Wear OS quality rule `WO-V15` requires a `48 × 48 dp` splash icon on a black background that **matches the app launcher icon**. Replace this asset before submitting.
* [ ] **Polish Wear OS Tile preview (`WO-V10`):** `wear/src/main/res/drawable/tile_presets_preview.xml` is currently a wireframe placeholder with blank bars. Replace it with an accurate preview matching `TimerPresetsTileService` (so the Tile picker and reviewers see real content), and remove the stale `res/drawable/tile_preview.png` / `res/drawable-round/tile_preview.png` ignore entries in `wear/lint.xml`.
* [ ] **Review Android Auto Backup rules:** Both `app/src/main/AndroidManifest.xml` and `wear/src/main/AndroidManifest.xml` set `android:allowBackup="true"`, while `app/src/main/res/xml/backup_rules.xml` and `app/src/main/res/xml/data_extraction_rules.xml` remain commented-out default templates (and `:wear` declares no custom rules). Before launch, configure explicit include/exclude rules (or disable backup if you don't want OS-managed restores) so restoring on a new device doesn't resurrect stale `ActiveTimerEntity` rows or dangling references to missing custom `.mp3` files.

### Target SDK, Architecture & Release Bundles
* [ ] **Verify 2026 target SDK & 64-bit requirements:**
  * Starting **August 31, 2026**, new apps and updates must target **Android 16 (API 36)+** for phones and **Android 15 (API 35)+** for Wear OS. Both modules already meet this (`:app` `targetSdk = 36`, `:wear` `targetSdk = 35`, `compileSdk = 37`).
  * Starting **September 15, 2026**, all Wear OS apps must support **64-bit architectures**. WristSync Timer is pure Kotlin/Java with no native `.so` libraries, so it satisfies both 64-bit and 16 KB page-size requirements automatically (re-verify if you ever add native dependencies).
* [ ] **Build signed Android App Bundles (`.aab`):** Google Play requires `.aab` bundles rather than `.apk` files:
  * Windows PowerShell:
    ```powershell
    .\gradlew.bat :app:bundleRelease :wear:bundleRelease
    ```
  * macOS / Linux:
    ```bash
    ./gradlew :app:bundleRelease :wear:bundleRelease
    ```
  * Outputs: `app/build/outputs/bundle/release/app-release.aab` and `wear/build/outputs/bundle/release/wear-release.aab`.
  * **Silent-unsigned gotcha:** If `keystore.properties` is missing or incomplete (`hasReleaseSigning` is `false`), `app/build.gradle.kts` and `wear/build.gradle.kts` still succeed and silently output **unsigned** bundles. Verify both `.aab` signatures before uploading:
    ```powershell
    jarsigner -verify -verbose -certs app\build\outputs\bundle\release\app-release.aab
    jarsigner -verify -verbose -certs wear\build\outputs\bundle\release\wear-release.aab
    ```
* [ ] **Understand R8 shrinking & `-dontobfuscate`:** Both `app/proguard-rules.pro` and `wear/proguard-rules.pro` enable R8 code and resource shrinking with `-dontobfuscate` and `-keepattributes SourceFile,LineNumberTable`. Android Vitals crash stack traces stay human-readable without uploading separate deobfuscation mappings (you can safely ignore benign Play Console reminders about missing mapping files). If you ever remove `-dontobfuscate`, AGP automatically bundles `mapping.txt` inside the `.aab`.

### Play App Signing & GitHub Releases Continuity (Critical Choice)
Choose one of these two signing strategies **before your first Play Console upload**—changing it later is not possible:

* [ ] **Option A — Let Google generate a new Play App Signing key *(Recommended for a clean Play start or new `applicationId`)*:**
  * Google generates and protects the final **app signing key**, and your local `.jks` becomes a resettable **upload key** (if you ever lose it, Google can reset it without locking you out of your app).
  * **Cross-channel warning:** Play Store APKs (Google-signed) and locally signed GitHub Release APKs (signed with your `.jks`) will have **different signing certificates**. That prevents in-place upgrades between GitHub and Play installs and **silently breaks Wear OS Data Layer sync** if a user installs `:app` from Google Play and `:wear` from GitHub Releases (or vice versa). If you keep posting GitHub APKs, download the matching Google-signed universal APKs from Play Console (**App bundle explorer → Downloads**).
* [ ] **Option B — Migrate your existing `.jks` as the Play App Signing key *(Only if keeping `com.dev.wristsynctimer` AND needing seamless upgrades / sync with existing GitHub v1.0.0 installs)*:**
  * Back up your `.jks` safely offline, then navigate to **Setup → App integrity → App signing** in Play Console and choose to **export and upload your existing app signing key** using Google's `pepk.jar` tool:
    ```powershell
    java -jar pepk.jar `
      --keystore=path\to\your-release.jks `
      --alias=your-key-alias `
      --output=encrypted_key.zip `
      --encryption-key=<GOOGLE_ENCRYPTION_KEY_FROM_CONSOLE>
    ```
  * Upload `encrypted_key.zip`. Your existing `.jks` becomes your upload key (or you can optionally rotate to a separate upload key later), keeping Play Store and GitHub Release signatures identical.

---

## 3. Permissions, Privacy & App Content Declarations

Because WristSync Timer rings accurately over the lock screen and bypasses Do Not Disturb, complete the permission and policy declarations under **Policy → App content** before releasing.

### Manifest Permission Summary

| Permission | Modules | Play Console Declaration | Review Notes |
| :--- | :---: | :--- | :--- |
| `USE_EXACT_ALARM` (API 33+) / `SCHEDULE_EXACT_ALARM` (`maxSdkVersion="32"`) | `:app`, `:wear` | **Alarms & Reminders** (Exact alarm) | Dedicated timer/alarm apps qualify as core functionality. |
| `USE_FULL_SCREEN_INTENT` | `:app`, `:wear` | **Full-screen intent** | Core alarm/timer ringing overlay. Once approved on Play, Android 14+ **auto-grants** this on Play installs (unlike sideloads); keep `canUseFullScreenIntent()` checks in case a user revokes it manually. |
| `FOREGROUND_SERVICE_SYSTEM_EXEMPTED` | `:app`, `:wear` | **Foreground services** (+ demo video) | Permitted for apps holding `USE_EXACT_ALARM` / `SCHEDULE_EXACT_ALARM`, including Android 15+ `BOOT_COMPLETED` recovery in `RingingService`. |
| `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | `:app`, `:wear` | **Foreground services** (+ demo video) | **High rejection risk**—see caveat below. |
| `POST_PROMOTED_NOTIFICATIONS` | `:app` only | None (policy-enforced) | Android 16+ Live Updates chip. Active, user-initiated timer countdowns are an approved use case; never use for promos or ads. |
| `POST_NOTIFICATIONS`, `FOREGROUND_SERVICE`, `WAKE_LOCK`, `VIBRATE`, `RECEIVE_BOOT_COMPLETED` | `:app`, `:wear` (`VIBRATE` also in `:shared`) | None | Standard permissions; no Play Console justification form required. |

* [ ] **Alarms & Full-Screen Intent declarations:** Select the **timer / alarm clock core functionality** justification for both exact alarms and `USE_FULL_SCREEN_INTENT`.
* [ ] **Foreground Service declarations (`systemExempted|mediaPlayback`):** Because `RingingService` declares **both** types in `:app` and `:wear`, Play Console requires justifying **each** type individually—including a brief text explanation, user impact if interrupted, and a **short hosted video** (e.g., an unlisted YouTube clip) showing a user starting a timer and the ringing foreground notification/overlay triggering.
  * **Review caveat & fallback:** Reviewers frequently scrutinize or reject `FOREGROUND_SERVICE_MEDIA_PLAYBACK` on timer apps because it is intended for user-facing media players rather than alarm/timer alerts. WristSync only uses `mediaPlayback` on API 29–33 or as a fallback in `RingingForegroundServicePolicy` (in `:app`) and `RingingService.promoteToForeground` (in `:wear`). If Google Play flags `mediaPlayback`, cap `<uses-permission android:name="android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK" android:maxSdkVersion="33" />` and update the fallback policy accordingly (or justify why API 29–33 needs it).
* [ ] **Privacy Policy URL:** Even with **zero network permissions** (neither `:app` nor `:wear` declares `INTERNET` or `ACCESS_NETWORK_STATE`) and no analytics/crash/ad SDKs, Play Console requires a live, publicly accessible Privacy Policy URL. Add a concise `PRIVACY.md` to this repository (or host it on GitHub Pages for a clean crawler-friendly URL) covering:
  * App name and public support/contact email.
  * Completely offline design with zero data collected, shared, or sold.
  * Local on-device storage (Room database + SAF-imported `.mp3` files under `filesDir/sounds/`).
  * Device-to-device sync solely via the local Wear OS Data Layer API.
  * Optional OS-managed Android Auto Backup (if kept enabled).
* [ ] **Data Safety Form:** Declare **"No"** to collecting user data and **"No"** to sharing user data.
* [ ] **Remaining Mandatory App Content Declarations:**
  * **App access:** All functionality is available without login credentials or special access.
  * **Ads:** **No** (no ad SDKs or ads).
  * **Content rating (IARC):** Complete the questionnaire honestly (expect **Everyone** / **PEGI 3**).
  * **Target audience & content:** Select **13+** or **18+** for a general-purpose utility to avoid triggering Families Policy review requirements (unless you explicitly design for children under 13).
  * **Advertising ID (`AD_ID`), Financial, Health, News, & Government apps:** Declare **No** / not applicable for each.

---

## 4. Wear OS Form Factor, Quality Review & Store Listing Assets

### Enable Wear OS Form Factor & Release Tracks
* [ ] **Opt in to Wear OS:** In Play Console, go to **Test and release → Setup → Advanced settings → Form factors → Add form factor → Wear OS** *(older Console layouts label this **Release → Setup → Advanced settings**)*.
* [ ] **Upload each `.aab` to its dedicated form-factor track:**
  * Upload `app-release.aab` (`:app`) to the **Phones, tablets, ChromeOS** track.
  * Switch the track's form-factor selector dropdown to **Wear OS only** and upload `wear-release.aab` (`:wear`).
  * *Note:* Listing updates and coordinated releases wait until **every** active form factor passes review. If a Wear OS review stalls, it can hold up updates to the phone listing until resolved or rolled back.

### Wear OS Quality Review Checklist (`WO-*`)
Google manually reviews Wear OS submissions against the [Wear OS app quality guidelines](https://developer.android.com/docs/quality-guidelines/wear-app-quality). Focus on these WristSync-relevant checks:

* [ ] **Standalone functionality (`com.google.android.wearable.standalone = true`, `WO-P2`):** Because `:wear` declares `standalone="true"`, test launching and running an ad-hoc timer on a watch with **no paired phone** (and confirm `android.hardware.type.watch` is declared without `android:required="false"`—already true in `wear/src/main/AndroidManifest.xml`).
* [ ] **Watch sizes & font scaling (`WO-V1`, `WO-V16`):** Verify zero clipping or overlapping on **both** standard emulator profiles—**Wear OS Small Round 1.2" (`192 dp`)** and **Wear OS Large Round 1.39" (`227 dp`)**—at both default and largest system font sizes.
* [ ] **Touch targets & navigation (`WO-V2`, `WO-V3`, `WO-V5`, `WO-V8`):** Confirm `48 × 48 dp` minimum touch targets, working swipe-to-dismiss navigation, state restoration from recents, and visible scrollbars when scrolling. *(Note: Rotary input requirement `WO-V7` was removed in February 2024, though supporting crown/bezel scrolling remains good UX.)*
* [ ] **Visual polish (`WO-V13`, `WO-V14`, `WO-V15`):** Black backgrounds on app and Tile screens, minimum `12 sp` essential / `10 sp` non-essential text, and a matching `48 × 48 dp` splash icon on black (see Section 2 blocker).
* [ ] **System surfaces (`WO-V4`, `WO-V10`):** Verify `OngoingActivity` chip for active/ringing timers, `TimerPresetsTileService` rendering and preview drawable, and `TimerComplicationDataSourceService` (`SHORT_TEXT`, `LONG_TEXT`, `RANGED_VALUE`) including the `00:00` ringing state.

### Store Listing Assets & Copy

| Asset / Field | Requirement | WristSync Notes |
| :--- | :--- | :--- |
| **App icon** | `512 × 512 px`, 32-bit PNG, ≤ `1024 KB`, full-bleed square | Do not bake rounded corners or drop shadows; Play applies masking. |
| **Feature graphic** | `1024 × 500 px`, JPEG or 24-bit PNG (no alpha), ≤ `15 MB` | Clean visual showing synced phone + watch timers. |
| **Phone screenshots** | 2–8 images, `16:9` or `9:16`, `320–3840 px` (≥ `1080 px` recommended), JPEG or 24-bit PNG (no alpha) | Highlight Active Timers, Presets + Custom `.mp3`, Home Screen Widget, and Lock Screen / Live Updates. |
| **Wear OS screenshots (`WO-G5`)** | 1–8 images (recommend 3–4), strictly **`1:1` square**, ≥ `384 × 384 px`, JPEG or 24-bit PNG (**no alpha**) | **UI only:** no watch frames/bezels, no circular masking, no transparency, and no marketing text overlays. **Include at least 1 Tile screenshot.** Use Android Studio's **Take Screenshot → `Play Store Compatible`** dropdown for clean captures. |
| **Title / Short / Full description** | Title ≤ `30` chars · Short ≤ `80` chars · Full ≤ `4,000` chars | **Mandatory (`WO-G2`):** Mention the **Tile** and **Watch Face Complication**; never say *"Android Wear"*. *(Explicitly mentioning "Wear OS" is no longer strictly required as of March 2026, though it still helps discoverability.)* |
| **Category & Pricing** | Category: **Tools** or **Productivity** · Price: **Free** | Setting a Play Store app to **Free is permanent**—it cannot be converted to a paid app later. |

---

## 5. Staged Testing & Navigating the 12-Tester Rule

### Step 1: Internal Testing Smoke Test *(Recommended for all accounts)*
Before inviting external testers, publish both `.aab` bundles to **Internal testing** (Phone and Wear OS tracks). Internal testing rolls out almost instantly to up to 100 tester emails with no full review delay. Use it on your own phone and watch to verify:
* End-to-end **Play-signed** Wear OS Data Layer sync and custom `.mp3` `Asset` transfer.
* Auto-granted `USE_FULL_SCREEN_INTENT` behavior on Play installs (Android 14+).
* Home screen widget, lock screen overlay, Live Updates chip, Tile, Complication, and Ongoing Activity chip.
* Play Console's automated **Pre-launch report** (checks crashes, accessibility, and screen layouts across test devices).

### Step 2: 12-Tester / 14-Day Closed Testing
*Skip this step if your personal developer account was created before November 13, 2023, or if you are using an Organization account.*

New personal accounts must complete a **Closed Test** (note: *Internal Testing does **not** count*) with at least **12 testers opted in continuously for 14 consecutive days** before applying for Production access.

* **Initial review first:** Your Closed Testing release must pass Google's initial review before the 14-day clock begins.
* **Where to find testers:**
  * **`r/AndroidClosedTesting`:** Mutual-testing community built specifically for the 14-day rule.
  * **`r/WearOS`:** Wear OS enthusiasts willing to test free, offline watch utilities and provide real feedback.
  * **Friends & family:** Testers do **not** all need a Wear OS watch—anyone with an Android phone who opts in and installs `:app` counts toward the 12.
* **Best practices to avoid resetting the clock or getting denied:**
  1. **Recruit 18–20 testers, not exactly 12:** Use a Google Group for easy opt-in management. If someone opts out or drops off and your count falls below 12, **the 14-day timer resets**.
  2. **Ensure real opt-in and usage:** Merely adding emails doesn't count—testers must click the opt-in link, install the app, and actually open it during the test window.
  3. **Ship at least one small update during the 14 days:** Pushing a feedback-driven polish update demonstrates active testing and gives you concrete details for the Production access questionnaire.
  4. **Write thorough Production access answers:** Explain clearly how you recruited testers, what feedback they gave, and what changed. Google's Production access review typically takes up to **~7 days**.

---

## 6. Ongoing Maintenance & Dual-Distribution Trade-Offs

Unlike GitHub Releases (where you only update when you want to), publishing on Google Play introduces ongoing obligations:

* **Annual `targetSdk` schedule (August 31 deadlines):**
  * Google advances its required `targetSdk` every year on **August 31** (typically with an optional extension form through **November 1**):
    * **Aug 31, 2026 baseline:** API `36` (Phone) / API `35` (Wear OS).
    * **Expected Aug 31, 2027:** API `37` (Phone) / API `36` (Wear OS).
  * Falling more than one API level behind hides your app from new users running newer versions of Android or Wear OS.
* **Dual-channel release workflow:** Pair this guide with [UPDATING_REMINDERS.md](UPDATING_REMINDERS.md). When cutting a release, bump `WRISTSYNC_VERSION_CODE` / `WRISTSYNC_VERSION_NAME` in `gradle.properties`, build signed `.aab` bundles (and optionally download matching universal APKs from Play Console if you still distribute via GitHub Releases), and upload each bundle to its respective **Phone** and **Wear OS** track. Remind users not to mix a Play-installed phone app with a locally signed GitHub watch APK (Option A signing mismatch).
* **Periodic policy re-declarations:** Expect occasional re-verification prompts for Data Safety, foreground services, exact alarms, or full-screen intents.
* **Manual Wear OS reviews:** Updates can occasionally pause for minor Wear OS UI/UX review feedback, which can hold back a coupled phone rollout until addressed.
* **Account activity:** Dormant personal developer accounts with no active/updated apps can be closed by Google after extended inactivity.
* **CI/CD note:** [.github/workflows/ci.yml](.github/workflows/ci.yml) currently runs unit tests, `lintDebug`, and debug APKs only (`keystore.properties` is gitignored). For low-cadence releases, manual local `.aab` builds and uploads remain simplest; automated Play Console publishing (service account + Gradle Play Publisher / Fastlane) can be added later if release cadence grows.
