# WristSync Timer — Google Play Store Transition Guide

**WristSync Timer** is currently distributed via **GitHub Releases**. Use this guide as a checklist if you decide to publish the phone (`:app`) and Wear OS (`:wear`) apps on the Google Play Store in the future.

---

## 1. Developer Account & Eligibility Check

1. Sign in at **[play.google.com/console](https://play.google.com/console)** to check if your Google account already has an active developer profile (or search Gmail for `"Google Play Console"` / `"Google Play Developer"` for old receipts or closure notices).
2. **Registration:** If you don't have an active account, registration requires a **$25 one-time fee** and identity verification.
   * **Personal Account:** Subject to Google's 12-tester closed testing requirement before Production access (see Section 5) *unless* the account was created before **November 13, 2023**.
   * **Organization Account:** Exempt from the 12-tester rule, but requires a registered business and a D-U-N-S number. *(Note: A personal account cannot be converted into an organization account later.)*

---

## 2. Code & Packaging Changes

Before uploading your first build to Play Console:

* [ ] **Lock in your `applicationId`:** Once published on Google Play, the package name (`com.dev.wristsynctimer`) can never be changed. If you prefer a GitHub-owned namespace (e.g., `io.github.wristsync.timer`), switch it *before* your first Play Console upload.
* [ ] **Split `versionCode` between `:app` and `:wear`:** Both modules currently read the same `WRISTSYNC_VERSION_CODE` from `gradle.properties`. Google Play requires every `.aab` under the same `applicationId` to have a unique `versionCode`.
  * *Recommended pattern:* Keep `WRISTSYNC_VERSION_CODE` in `gradle.properties` as your base number, and compute distinct codes in Gradle (e.g., `baseCode * 10 + 1` for `:app` and `baseCode * 10 + 2` for `:wear`).
* [ ] **Build Android App Bundles (`.aab`):** Google Play requires `.aab` bundles instead of `.apk` files:
  ```powershell
  .\gradlew.bat :app:bundleRelease :wear:bundleRelease
  ```
* [ ] **Play App Signing:** Opt in to Play App Signing on your first upload. Google will manage the final release signing key, and your existing `.jks` becomes your **upload key**. Because both `:app` and `:wear` are signed with the same Play App Signing key, Wear OS Data Layer sync will continue working out of the box.

---

## 3. Permissions, Privacy & Policy Declarations

Because WristSync Timer rings over the lock screen and cuts through Do Not Disturb, Play Console will prompt for a few standard declarations:

* [ ] **Exact Alarms (`SCHEDULE_EXACT_ALARM` / `USE_EXACT_ALARM`):** Select the timer/alarm core functionality justification.
* [ ] **Full-Screen Intent (`USE_FULL_SCREEN_INTENT`):** Select the timer/alarm core functionality justification for the ringing overlay.
* [ ] **Foreground Service:** Declare your ringing foreground service type and provide a brief explanation (Google may occasionally ask for a short screen recording demonstrating the timer ringing).
* [ ] **Privacy Policy URL:** Even with zero network permissions, Play Console requires a public Privacy Policy URL. Add a simple `PRIVACY.md` to this repository (or host it via GitHub Pages) stating that WristSync Timer is completely offline and collects no user data.
* [ ] **Data Safety Form:** Complete the form declaring **"No data collected"** and **"No data shared."**

---

## 4. Wear OS Form Factor & Store Assets

* [ ] **Enable Wear OS Form Factor:** In Play Console, go to **Release → Setup → Advanced settings → Form factors** and opt in to **Wear OS** so you can upload `:wear`'s `.aab` alongside `:app`'s.
* [ ] **Prepare for Wear OS Quality Review:** Google manually reviews Wear OS submissions for:
  * Circular screen clipping and safe margins.
  * Rotary input and scrolling ergonomics.
  * Proper rendering of the Wear OS Tile and Watch Face Complication.
  * Accurate standalone/companion declarations.
* [ ] **Create Store Listing Assets:**
  * App icon: `512 × 512` PNG.
  * Feature graphic: `1024 × 500` PNG/JPEG.
  * Phone screenshots: At least 2 phone screenshots.
  * Wear OS screenshots: Dedicated `1:1` square watch screenshots (plain screen captures without watch bezel frames).

---

## 5. Navigating the 12-Tester Closed Testing Rule

*Skip this section if your personal developer account was created before November 13, 2023, or if you are using an Organization account.*

New personal accounts must run a **Closed Test** with at least **12 testers opted in continuously for 14 days** before applying for Production access.

* **Where to find testers:**
  * **`r/AndroidClosedTesting`:** Mutual-testing community on Reddit built specifically for the 14-day rule.
  * **`r/WearOS`:** Wear OS enthusiasts are often willing to test free, offline watch utilities and give real feedback.
  * **Friends & family:** Testers do **not** all need a Wear OS watch—anyone with an Android phone who opts in and installs `:app` counts toward the 12.
* **Best practices to avoid resetting the 14-day clock:**
  1. **Aim for 16–20 testers, not exactly 12:** If someone uninstalls or opts out and the count dips below 12, the 14-day timer resets.
  2. **Ship at least one small update during the test:** Google's production review questionnaire asks what feedback you received and what you changed—pushing a minor polish update gives you concrete details to report.

---

## 6. Ongoing Maintenance Trade-Offs to Keep in Mind

Unlike GitHub Releases (where you only update when you want to), publishing on Google Play introduces ongoing requirements:

* **Annual `targetSdk` bumps:** Google requires apps to target recent Android API levels each year to remain discoverable and updatable.
* **Periodic policy re-declarations:** Occasional updates to Data Safety, foreground service, or permission forms.
* **Manual Wear OS reviews:** Updates can occasionally be paused for minor Wear OS UI/UX review feedback.
* **Account activity:** Dormant personal developer accounts can be closed by Google if left inactive for extended periods.