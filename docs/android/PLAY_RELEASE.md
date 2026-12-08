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

**Now on the board's PC** (board, 2026-12-07): `bash android/scripts/build-local.sh --release` with the upload key in `ANDROID_UPLOAD_KEYSTORE` and its passwords (see the script's header) writes `android/build/local/roadprint-<version>-<code>.aab`; add `--upload internal|alpha` to send it to Play. The GitHub workflow below stays as a manual fallback. GitHub → Actions → **android-app** → Run workflow → branch `main` → tick **release** → Run. About 45 minutes. When it is green, download two artifacts:

- **`roadprint-release-aab`**: `roadprint-1.0.0-<run>.aab`, signed with the upload key. Without the secrets, the job warns and builds an unsigned bundle, which Play rejects.
- **`play-store-screenshots`**: seven 1080 × 1920 phone screenshots (trip, three share cards, My map, Drive, You), status bar in demo mode.

## 4. Upload to internal testing [board]

1. Play Console → RoadPrint → **Test and release → Testing → Internal testing → Create new release**.
2. If asked, accept **Play App Signing** with a Google-generated key.
3. Upload the `.aab`. Release name: `1.0.0 (<run>)`. Release notes: copy `fastlane/metadata/android/en-US/changelogs/default.txt`.
4. **Testers** tab: create an email list (yourself plus up to 100 testers) and copy the opt-in link to the testers.
5. Review and roll out. Internal builds are usually available within minutes, with no review.

## 5. App content (Policy → App content) [board]

Play asks for these before closed testing and production. The answers fit release builds from main from version code 71 on: Pro is sold through RevenueCat, there is no login, no ads and no analytics, and Android backup is off (`allowBackup="false"`). Checked on 2026-12-04 against the merged manifest of version code 71: no `AD_ID` and no photo or media permissions (the Print card uses the system photo picker).

Open each item in Play Console's list, answer as below, and press **Save**. Items that don't apply to the app (Photo and video permissions, background location) don't appear.

| Form | Answer |
|---|---|
| **Privacy policy** | `https://rimasbac.github.io/roadprint/privacy.html` (live, with its Android section) |
| **App access** | *All functionality in my app is available without any access restrictions*. There is no login. Pro is an ordinary subscription |
| **Ads** | *No, my app does not contain ads* |
| **Content rating** | See §5.1 |
| **Target audience and content** | Age groups: tick **18 and over** only. *Could your app unintentionally appeal to children?* **No**. Leave the Teacher Approved programme unticked |
| **News apps** | *My app is not a news app* |
| **Data safety** | See §6 |
| **Government apps** | *My app is not developed by or on behalf of a government* |
| **Financial features** | *My app doesn't provide any financial features* (selling a subscription doesn't count) |
| **Health apps** | Tick none: *My app does not have any health features* |
| **Advertising ID** | *Does your app use advertising ID?* **No** |
| **Foreground service permissions** | See §7 |

### 5.1 Content rating questionnaire (IARC)

1. **Email**: the project's contact address (`roadprint.info@gmail.com`).
2. **Category**: *All other app types* (Utility, Productivity, Communication or Other). Not a game.
3. Answer **No** to every content question: violence, blood, fear, sexuality, nudity, language, controlled substances, crude humour, gambling and simulated gambling, hate symbols.
4. Miscellaneous:
   - *Does the app allow users to interact or exchange content with each other?* **No**. Share cards leave through the system share sheet, outside the app.
   - *Does the app share the user's current physical location with other users?* **No**. Nothing is sent to other users. A card the driver chooses to share shows a past, end-trimmed route, not their live position.
   - *Does the app allow users to purchase digital goods?* **Yes** (RoadPrint Pro).
   - *Is the app a web browser or search engine?* **No**.
   - *Is the app primarily a news or educational product?* **No**.
5. **Save** → **Calculate rating** → **Submit**. Expect *Everyone* / PEGI 3 / USK 0, with "In-app purchases".

## 6. Data safety answers [board submits]

The form follows Google's definitions: data counts as *collected* when it leaves the phone. It is *shared* only when it goes to a third party that isn't working for us, and a transfer the user starts and expects doesn't count. What stays on the phone isn't declared.

**Step 1, Overview**: Next.

**Step 2, Data collection and security**

| Question | Answer |
|---|---|
| Does your app collect or share any of the required user data types? | **Yes** |
| Is all of the user data collected by your app encrypted in transit? | **Yes** (HTTPS: RevenueCat and the tile host) |
| Which methods of account creation does your app support? | **My app does not allow users to create an account** |
| Do you provide a way for users to request that their data is deleted? | **Yes**. Trips: You → About and privacy → Delete all data. Purchase data held by RevenueCat: email the contact address and we delete the customer in RevenueCat |
| Has your app undergone an independent security review? | **No** (leave unticked) |

**Step 3, Data types**: tick exactly three:

- **Location → Approximate location**
- **Financial info → Purchase history**
- **Device or other IDs**

Leave everything else unticked. That includes **Precise location** (GPS points are processed and stored only on the phone), Photos (a Print card photo stays on the phone), Files and docs (exports go only where the user sends them), App activity, App info and performance (no analytics or crash SDK), Personal info, Messages, Contacts, Calendar, Health and fitness, Web browsing and Audio.

**Step 4, Data usage and handling**: for each ticked type:

| | Approximate location | Purchase history | Device or other IDs |
|---|---|---|---|
| Collected / shared | **Collected**. Not shared | **Collected**. Not shared | **Collected**. Not shared |
| Processed ephemerally? | **Yes** | **No** | **No** |
| Required or optional? | **Users can choose** (only when they make a Terrain card) | **Required** | **Required** |
| Purposes | **App functionality** | **App functionality**, **Analytics** | **App functionality** |
| Why | The Terrain card downloads public elevation tiles for the card's area from the AWS Terrain Tiles dataset (ADR 0006). The tile coordinates reveal the general region, never the route, and no identifier is sent | RevenueCat (our service provider) checks whether Pro is active. RevenueCat's own Data safety guide lists Purchase history with these purposes | RevenueCat creates an anonymous app-install ID to link purchases to the install. RevenueCat lists this type as optional for apps without ad identifiers. We declare it because the privacy policy names this ID |

**Step 5, Preview**: check that the summary shows the three types, *No data shared with third parties*, *Data is encrypted in transit* and *You can request that data be deleted*. Then **Submit**.

Keep this in step with `docs/privacy.html`. If a new network feature or SDK is added, update both.

## 7. Foreground service declaration [board submits]

Play Console asks why the app uses `FOREGROUND_SERVICE_LOCATION` (the only foreground service type in the manifest).

- **Task**: the option for location tracking or navigation that the user starts. If the list has nothing closer, choose *Other* and rely on the description.
- **Description**: "RoadPrint records the route of a drive. The driver taps Start Trip before driving, and the app records GPS positions through a foreground service of type location until they tap End Trip, including while the screen is locked. A notification shows that a trip is being recorded for the whole time. The app asks for location only while in use and does not request background location."
- **Impact if deferred or interrupted**: "The drive would have gaps or be lost. GPS points must be captured continuously while the trip is recording."
- **Video** (required): a 30–60 second screen recording on a phone. Tap Start Trip, lock the screen, show the "Recording" notification, unlock, tap End Trip and show the trip summary. Upload it to YouTube as *unlisted* and paste the link.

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

## 8b. Tester Pro (closed testing) [board decides, agents build]

Closed testers get Pro free, like TestFlight testers on iOS (ROA-124). Board decision, 2026-12-04.

- **Build:** `bash android/scripts/build-local.sh --release --tester-pro --upload alpha` on the board's PC (or the fallback `gh workflow run android-app --ref main -f release=true -f tester_pro=true`). The AAB is named `roadprint-<version>-<code>-testerpro.aab`. Every install of it has Pro without the paywall, for 90 days from the build, and nothing is bought through Google Play. Testers who aren't license testers would otherwise be charged real money.
- **Upload:** `python3 Tools/stores/play_upload.py roadprint-1.0.0-<run>-testerpro.aab --track alpha`. The release name then says *TESTER PRO, never promote to production*.
- **Never promote a tester Pro release to production.** Unlike iOS, Android can't tell a closed-test install from a store install, so the build flag alone decides. For production, build a fresh AAB without `tester_pro` (it is off by default) and upload that. The 90-day end date only limits the damage if one slips through.
- **Purchase tests** (license testers) need a build without `tester_pro`, such as version code 71 on the internal track. A tester who is on both tracks gets the higher version code.

## 9. Then

- **Closed testing**: a personal account needs 12 testers opted in for 14 days in a row before it can apply for production ([PLAY_STORE.md](PLAY_STORE.md) §1). Start it as soon as the internal build works on your phone.
- Read the **pre-launch report** (Play tests the build on real devices automatically) and **Android vitals** after each upload.
- Later: upload from CI with a service account (`fastlane supply` to the internal track), done for Pro: Play Billing through RevenueCat.
