# First Google Play test release (internal testing)

- Date: 2026-12-02. App: **`com.roadprint.app`** (created by the board in Play Console).
- What ships: the Android app on `main`, versionName 1.0.0 and versionCode = the CI run number. Pro is sold through Google Play Billing via RevenueCat (`pro/`, the same paywall as iOS). The release build needs the `REVENUECAT_ANDROID_KEY` secret (RevenueCat → Apps → RoadPrint (Play Store) → public SDK key, `goog_…`); without it the paywall says "Pro isn't available". Play needs subscription `pro` with base plans `monthly` and `yearly` (7-day free trial offer on `yearly`), attached in RevenueCat to entitlement `pro` and the current offering (docs/release/RELEASE_SETUP.md B3–B6).
- Everything in **[board]** steps needs your accounts or secrets. Agents never do those (AGENTS.md §6, §8).

## 1. Create the upload key [board, once]

Play App Signing keeps the real signing key at Google; you sign uploads with an **upload key**. If it is ever lost, Google can reset it.

1. In PowerShell, in a folder **outside the repo** (for example `Documents\RoadPrint keys`):

   ```powershell
   keytool -genkeypair -v -keystore roadprint-upload.jks -alias upload -keyalg RSA -keysize 4096 -validity 10000
   ```

   Choose a strong password and write it down. The name fields can be your own name and country.
2. Keep two copies of `roadprint-upload.jks` and its password offline (for example a USB stick and a password manager).
3. Make the base64 text GitHub needs:

   ```powershell
   [Convert]::ToBase64String([IO.File]::ReadAllBytes("roadprint-upload.jks")) | Set-Content -NoNewline roadprint-upload.b64
   ```

## 2. Add four repository secrets [board, once]

GitHub → RimasBac/roadprint → Settings → Secrets and variables → Actions → New repository secret:

| Name | Value |
|---|---|
| `ANDROID_UPLOAD_KEYSTORE_B64` | the whole content of `roadprint-upload.b64` |
| `ANDROID_UPLOAD_KEYSTORE_PASSWORD` | the keystore password |
| `ANDROID_UPLOAD_KEY_ALIAS` | `upload` |
| `ANDROID_UPLOAD_KEY_PASSWORD` | the key password (the same as the keystore password if you pressed Enter when asked) |

Then delete `roadprint-upload.b64`.

## 3. Build the bundle and the screenshots

GitHub → Actions → **android-app** → Run workflow → branch `rp/android-parity` → tick **release** → Run. About 45 minutes. When it is green, download two artifacts:

- **`roadprint-release-aab`**: `roadprint-1.0.0-<run>.aab`, signed with the upload key. Without the secrets, the job warns and builds an unsigned bundle, which Play rejects.
- **`play-store-screenshots`**: seven 1080 × 1920 phone screenshots (trip, three share cards, My map, Drive, You), status bar in demo mode.

## 4. Upload to internal testing [board]

1. Play Console → RoadPrint → **Test and release → Testing → Internal testing → Create new release**.
2. If asked, accept **Play App Signing** with a Google-generated key.
3. Upload the `.aab`. Release name: `1.0.0 (<run>)`. Release notes: copy `fastlane/metadata/android/en-US/changelogs/default.txt`.
4. **Testers** tab: create an email list (yourself plus up to 100 testers) and copy the opt-in link to the testers.
5. Review and roll out. Internal builds are usually available within minutes, with no review.

## 5. App content (Policy → App content) [board]

Play asks for these before most releases. The answers below fit this build.

| Form | Answer |
|---|---|
| **Privacy policy** | `https://rimasbac.github.io/roadprint/privacy.html`. Its Android section is on this branch (`docs/privacy.html`) and goes live when it reaches the published site |
| **App access** | All functionality is available without special access. There is no login |
| **Ads** | No, the app contains no ads |
| **Content rating** | Category: *Utility, Productivity, Communication or Other*. Violence, sexuality, language, controlled substances, gambling: **No**. Users interact or share content in the app: **No** (sharing goes out through the system share sheet). Shares location with other users: **No**. Digital purchases: **Yes** (RoadPrint Pro subscription) |
| **Target audience** | 18 and over. Not designed for children |
| **News app** | No |
| **Health / financial / government** | No |
| **Data safety** | See §6 |
| **Foreground service permissions** | See §7 |
| **Advertising ID** | The app does not use an advertising ID |

## 6. Data safety answers [board submits]

- **Does your app collect or share any of the required user data types?** Yes, for one type:
  - **Location → Approximate location**: *Collected*: yes. *Shared*: no. *Processed ephemerally*: yes. *Required or optional*: optional (only when the user makes a Terrain card). *Purpose*: App functionality. Why: the Terrain card downloads elevation tiles for the trip's area from the AWS Terrain Tiles dataset (ADR 0006). The tile coordinates show the general region, never the route, and no identifier is sent.
  - **Precise location**: not collected. It is processed on the phone only and never leaves it, except in files the user exports or shares themselves.
  - Nothing else: no personal info, financial info, health, messages, photos (a photo picked for the Print card stays on the phone), contacts, app activity, web history, device IDs, crash logs or diagnostics.
- **Is all user data encrypted in transit?** Yes (HTTPS).
- **Do you provide a way for users to request that their data is deleted?** Yes: You → About and privacy → Delete all data, and deleting the app. There are no accounts.
- **Independent security review**: No.

Pro is sold, so also declare: **Financial info → Purchase history** and **App activity / Device or other IDs → an app-scoped user ID**, both *Collected*, *not shared*, purpose *App functionality*, processed by RevenueCat to check the subscription (follow RevenueCat's Data safety guide).

## 7. Foreground service declaration [board submits]

Play Console asks why the app uses `FOREGROUND_SERVICE_LOCATION`.

- **Task**: *Navigation / location tracking started by the user*.
- **Description**: "RoadPrint records the route of a drive. The driver taps Start Trip before driving, and the app records GPS positions through a foreground service of type location until they tap End Trip, including while the screen is locked. A notification shows that a trip is being recorded for the whole time. The app asks for location only while in use and does not request background location."
- **Video** (required): a 30–60 second screen recording on a phone. Tap Start Trip, lock the screen, show the "Recording" notification, unlock, tap End Trip, and show the trip summary. Upload it to YouTube as *unlisted* and paste the link.

## 8. Store listing (Grow → Store presence → Main store listing) [board]

Everything is in `fastlane/metadata/android/en-US/`:

| Field | File |
|---|---|
| App name (30) | `title.txt` |
| Short description (80) | `short_description.txt` |
| Full description (4,000) | `full_description.txt` |
| App icon 512 × 512 | `images/icon.png` |
| Feature graphic 1024 × 500 | `images/featureGraphic.png` (`python3 Tools/design/play-graphics.py` regenerates both) |
| Phone screenshots | the `play-store-screenshots` artifact from §3 (pick 4–8) |
| Category | Maps & Navigation |
| Contact email | the project's own Google account |
| Website | `https://rimasbac.github.io/roadprint/` |

Internal testing works without a finished listing. Closed testing and production need it.

## 9. Then

- **Closed testing**: a personal account needs 12 testers opted in for 14 days in a row before it can apply for production ([PLAY_STORE.md](PLAY_STORE.md) §1). Start it as soon as the internal build works on your phone.
- Read the **pre-launch report** (Play tests the build on real devices automatically) and **Android vitals** after each upload.
- Later: upload from CI with a service account (`fastlane supply` to the internal track), done for Pro: Play Billing through RevenueCat.
