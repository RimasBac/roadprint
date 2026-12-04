# RoadPrint release setup: App Store, Google Play, RevenueCat and agent access

- Date: 2026-12-03. Audience: **the board** (every step marked **[board]**) and agents (what they may do once the board is done).
- Builds on, and doesn't replace: [docs/android/PLAY_STORE.md](../android/PLAY_STORE.md) (Play plan and policy answers), [docs/pro.md](../pro.md) (Pro rules), [docs/BUILD_PIPELINE.md](../BUILD_PIPELINE.md) (CI and TestFlight), [fastlane/metadata/APP_PRIVACY.md](../../fastlane/metadata/APP_PRIVACY.md).
- Creating accounts, paying, identity, and creating or rotating keys stay board-only (AGENTS.md §6). Once the keys exist, agents edit store data through the APIs and ask the board before releases, prices, refunds and deletions ([AGENT_STORE_ACCESS.md](AGENT_STORE_ACCESS.md)).
- Google Play account: opened and paid on 2026-12-03 (earlier than the 2026-11-26 plan, because Apple's verification is slow). The "decision to revisit" in §0 is settled.

## 0. Where things stand (Paperclip, 2026-12-03)

| Area | State | Open board issue |
|---|---|---|
| iOS 1.0 build | Build **21** (1.0.0, Pro included, RevenueCat key set) is on TestFlight | — |
| RevenueCat iOS | Project, iOS app, both products, current offering (`defaults`, monthly + annual) and `REVENUECAT_PUBLIC_KEY` done | [ROA-99](/ROA/issues/ROA-99): Apple agreement, subscriptions, entitlement check, server notifications |
| App Store submission | Metadata, screenshots, review notes ready in the repo | [ROA-97](/ROA/issues/ROA-97) |
| iCloud | Schema not yet deployed to Production | [ROA-81](/ROA/issues/ROA-81) |
| Real drive | Not done | [ROA-36](/ROA/issues/ROA-36) |
| Android | App on branch `rp/android-parity` (not on `main`). Play app **`com.roadprint.app`** created 2026-12-02, release 1.0 on Internal testing | none yet |

**Decision to revisit.** The board decided on 2026-11-26/30 that the Play Console account waits until the iOS launch (PLAN.md §1). The steps in Part C can start earlier if you change that. Starting the **account** early costs $25 and only helps: verification takes days to two weeks, and the 14-day closed test can't start without it. **Package names:** Google Play uses **`com.roadprint.app`** (fixed by the first upload on 2026-12-02). The iOS app, App Store Connect and the RevenueCat iOS app use **`com.rimasbac.roadprint`**.

**Order that wastes the least waiting:**
1. Finish iOS (Part A). Apple's paid-apps approval can take days, so do A1 today.
2. In parallel, Play account + payments profile (C1–C2): pure waiting time.
3. When Android Phase 1 has a signed build: app record, signing, internal track (C3–C5), agent access (Part D), RevenueCat Android (B3–B5).
4. Recruit 12 Android testers early; closed test runs 14 days (C6), then production access (C9).

---

## Part A. iOS: what is left before 1.0 goes live

### A1. Apple paid apps [board], from ROA-99
1. App Store Connect → **Business**: sign the **Paid Apps Agreement**, add the bank account, complete tax (W-8BEN for Lithuania). Wait until it reads **Active**. Without it no purchase works, not even for App Review.
2. **EU trader status** (App Store Connect → Business → Digital Services Act). Without it the app is not available in the EU.
3. **App Store Small Business Program** (developer.apple.com/app-store/small-business-program): Apple's cut drops from 30 % to 15 %.

### A2. Subscriptions in App Store Connect [board]
1. RoadPrint → **Subscriptions** → group **RoadPrint Pro**:
   - `com.rimasbac.roadprint.pro.monthly`, 1 month, $4.99
   - `com.rimasbac.roadprint.pro.yearly`, 1 year, $39.99, introductory offer: 7-day free trial
2. Each: display name, description "All-time map with filters and video trip cards.", and a review screenshot of the paywall (1320 × 2868). Status must read **Ready to Submit**.
3. **App Information → App Store Server Notifications**: paste RevenueCat's URL (RevenueCat → Apps → RoadPrint iOS → *Apple Server Notification URL*) for **Production and Sandbox**, Version 2.

### A3. RevenueCat check [board]
1. RevenueCat → **Product catalog → Entitlements → `pro`**: both App Store products attached. If one is missing, a buyer pays and stays Free.
2. **Offerings**: the offering with `$rc_monthly` and `$rc_annual` is marked **Current** (the app reads whichever is current).
3. **Apps → RoadPrint iOS**: the In-App Purchase key (.p8) shows as valid.

### A4. Sandbox purchase on build 21 [board]
1. App Store Connect → Users and Access → **Sandbox** → add a tester (a new email address, not your Apple ID).
2. iPhone → Settings → App Store → **Sandbox Account** → sign in with it.
3. Build 21 predates the tester-Pro switch (ROA-124, merged 2026-11-24), so its paywall is real. Any **newer** dispatched build gives TestFlight testers Pro for free; for a purchase test on a newer build, dispatch one with `-f tester_pro=false` (BUILD_PIPELINE.md, *Tester Pro*). Buy Yearly → All time map and Video card unlock → delete and reinstall → **Restore** → Pro is back.
4. RevenueCat → **Customers**: the sandbox purchase shows (toggle *Sandbox data*).

### A5. iCloud and drive [board]
1. ROA-81 step 1: CloudKit Console → Deploy schema changes → Production.
2. ROA-81 restore test and ROA-36 real drive on the release build.

### A6. Submit 1.0 [board], ROA-97
1. Pick the build. Build 21 is fine for review (no tester-Pro code). A newer build for review **must** be made with `tester_pro=false` (`gh workflow run testflight --ref main -f tester_pro=false`, or a `v*` tag), because App Review also runs in the sandbox.
2. Version page: texts from `fastlane/metadata/en-US/`, the 5 screenshots from `Design/appstore/out/`, review notes from `fastlane/metadata/review_information/notes.txt`, the background-location screen recording as attachment.
3. **App Privacy** exactly as `fastlane/metadata/APP_PRIVACY.md` (Purchase History + Device ID via RevenueCat, App Functionality, not linked, not tracking).
4. **In-App Purchases and Subscriptions**: add **both** subscriptions to the version. Apple reviews a first subscription only together with an app version.
5. Terms: the description (or App Information → License Agreement) links Apple's standard EULA or your own; the paywall shows price, period, auto-renew and links to Privacy and Terms (guideline 3.1.2).
6. Release option **Manually release**. Press Release only after A5.1.

---

## Part B. RevenueCat: the full setup for both stores

One RevenueCat project, **RoadPrint**, holds both apps. Entitlement `pro` is shared; Pro is still **per store** in v1 (PLAN.md Q3), because v1 has no accounts.

### B1. Project and iOS app — done
Recorded on ROA-99 (2026-11-20). Remaining checks are A2.3 and A3.

### B2. Keys and who holds them

| Key | Prefix | Where it lives | Who |
|---|---|---|---|
| iOS public SDK key | `appl_` | GitHub secret `REVENUECAT_PUBLIC_KEY` (exists) | CI build |
| Android public SDK key | `goog_` | GitHub secret `REVENUECAT_ANDROID_KEY` (new, B4) | CI build |
| Secret API key (v2) for agents | `sk_` | Env var `REVENUECAT_API_KEY` on this PC and in Paperclip (Part D) | Agents: products, entitlements, offerings, customers |

### B3. Google Play service credentials [board] (after C3 exists)
RevenueCat needs its **own** service account, separate from the agents' one in Part D (different permissions).

1. Google Cloud Console → create (or pick) project **roadprint-play**. Enable **Google Play Android Developer API**, **Google Play Developer Reporting API**, and **Cloud Pub/Sub API**.
2. IAM & Admin → Service Accounts → **Create service account** `revenuecat-play`. On *Grant access*, add the Cloud roles **Pub/Sub Editor** and **Monitoring Viewer** (use Pub/Sub Admin if creating the topic later fails). Done.
3. The service account → **Keys → Add key → Create new key → JSON**. Download.
4. Play Console → **Users and permissions → Invite new users** → paste the `client_email` from the JSON. Grant at **account level** (RevenueCat validates more reliably than with app-only scope):
   - View app information and download bulk reports (read-only)
   - View financial data, orders, and cancellation survey responses
   - Manage orders and subscriptions
   - Manage store presence
   → **Invite user**.
5. RevenueCat → Project → **Apps → + New → Play Store**: package `com.roadprint.app`. Upload the JSON under **Service Account Credentials JSON** → Save.
6. Validation can take **up to 36 hours** ("Invalid Play Store credentials" until then). Workaround RevenueCat suggests: edit and save a subscription description in Play Console, then revert it. Use **Check credentials** to re-run.
7. Delete your local copy of the JSON. Don't delete the key in Google Cloud: RevenueCat uses it.

### B4. Real-time developer notifications (RTDN) [board]
1. RevenueCat → Play Store app settings → under the credentials, let RevenueCat **create a Pub/Sub topic** → **Connect to Google** → copy the topic ID.
2. Play Console → RoadPrint → **Monetize with Play → Monetization setup → Real-time developer notifications**: paste it in *Topic name*; Notification content **Subscriptions, voided purchases, and all one-time products** → Save.
3. **Send test notification** → RevenueCat shows *Last received* with a fresh time.
4. If it fails: on the topic, add principal `google-play-developer-notifications@system.gserviceaccount.com` with role **Pub/Sub Publisher**.
5. Leave *Track new purchases from server-to-server notifications* **off** (the app reports purchases through the SDK).

### B5. Android products in RevenueCat [board, after C8]
1. **Product catalog → Products → Import** from Play: `pro:monthly`, `pro:yearly` (subscription `pro`, base plans `monthly` and `yearly`).
2. Attach both to the **existing `pro` entitlement**.
3. Add them to the current offering: `pro:monthly` → `$rc_monthly`, `pro:yearly` → `$rc_annual` (the same packages the iOS products sit in).
4. Copy the Android **public SDK key** (`goog_…`) → GitHub secret `REVENUECAT_ANDROID_KEY`.

### B6. Testing Android purchases [board]
1. Play Console → **Settings → License testing** → add the testers' Google accounts. License testers buy for free; renewals are accelerated (a month ≈ 5 minutes).
2. Test on the internal track: buy, renewal, cancel, grace period, restore on a second device. Check each in RevenueCat → Customers (sandbox).
3. Beta drivers: Play **promo codes** for a free Pro period (PLAY_STORE.md §4).

**Not needed:** RevenueCat Paywalls (we have our own), webhooks, Stripe or web billing.

---

## Part C. Google Play Console

### C1. Developer account [board]
1. Use the project's **own Google account** (not your personal one), with 2-step verification on.
2. play.google.com/console → **Create account → Yourself (personal)** (board decision Q1). Pay **$25** once.
3. Identity verification: legal name, address, phone, ID document. Days to ~2 weeks.
4. **Developer page / contact details**: support email `roadprint.info@gmail.com`, website `https://rimasbac.github.io/roadprint/support.html`. Because RoadPrint sells subscriptions, Play may display a contact address publicly. Check what Play shows before you go further.
5. Add a recovery path: a second Owner/Admin, or written recovery steps stored offline.

### C2. Payments profile [board]
1. Play Console → **Setup → Payments profile** → create (or link) the profile: legal name, address, bank account.
2. Tax info: W-8BEN (non-US individual). VAT: Google collects and remits for Play sales in most countries.
3. Wait for **merchant account** status: 1–3 days. You can't create subscriptions without it.

### C3. Create the app [board]
1. Done 2026-12-02: app **RoadPrint**, package **`com.roadprint.app`**, Free. (Later: rename the listing to **RoadPrint: Trucker Heatmap** if wanted; the title comes from `fastlane/metadata/android/en-US/title.txt`.)
2. Free cannot later become paid. Pro is an in-app subscription, so Free is right.

### C4. Signing [board]
1. **Play App Signing** stays on (default for AABs): Google holds the app signing key.
2. Generate the **upload key** on your own computer:
   ```powershell
   keytool -genkeypair -v -keystore roadprint-upload.jks -alias upload -keyalg RSA -keysize 4096 -validity 10000
   ```
3. Store an offline copy (password manager + USB). Then add GitHub → Settings → Secrets → Actions:
   - `ANDROID_UPLOAD_KEYSTORE_B64` (base64 of the .jks: `[Convert]::ToBase64String([IO.File]::ReadAllBytes("roadprint-upload.jks"))`)
   - `ANDROID_UPLOAD_KEYSTORE_PASSWORD`, `ANDROID_UPLOAD_KEY_ALIAS` (`upload`), `ANDROID_UPLOAD_KEY_PASSWORD`
4. If the upload key is ever lost, Google can reset it (Play Console → App integrity). The signing key stays safe with Google.

### C5. First upload, internal track [board, once]
1. Done 2026-12-02: the first signed **AAB** of `com.roadprint.app` (see `docs/android/PLAY_RELEASE.md` on `rp/android-parity`) (`targetSdk 36`, which Play requires for new apps since 31 Aug 2026; `minSdk 29`).
2. **Test and release → Testing → Internal testing → Create new release** → upload the AAB → release notes → **Save → Review → Start rollout**.
3. Testers tab: create a list with your own and the team's Google accounts → copy the opt-in link → open it on the Android phone → install.
4. From now on the Publishing API works, so agents can upload to any track (Part D).

### C6. Closed test: 12 testers × 14 days [board]
Required for personal accounts created after 13 Nov 2023 before production access.
1. Create a **Google Group** (e.g. `roadprint-beta@googlegroups.com`) → drivers join it.
2. **Closed testing → Create track** → Testers: the Google Group → rollout a build.
3. At least **12 testers opted in continuously for 14 days**, and still opted in when you apply. Don't pause or halt the track during the 14 days. Google also checks engagement: ask testers to actually record a trip and give feedback in Play.
4. Recruit 15–20 to keep a margin; the beta channel (plan §12) is the source.

### C7. App content (policy forms) [agents draft, board submits]
Field-by-field answers are in [docs/android/PLAY_RELEASE.md](../android/PLAY_RELEASE.md) §5–7 (background in PLAY_STORE.md §5). The board goes through **Policy → App content** and fills:
1. Privacy policy: `https://rimasbac.github.io/roadprint/privacy.html` (live, with its Android section).
2. **Data safety** (PLAY_RELEASE.md §6): location processed and stored on device; RevenueCat purchase history + app user ID; encrypted in transit; deletion in app.
3. **Foreground service** (`location` type): description + **video** of Start Trip and the ongoing notification.
4. Ads: none. Target audience: 18+. Content rating (IARC questionnaire). Account deletion: no accounts. News/health/government/financial: no.
5. Do not declare background location (PLAY_STORE.md §5).

### C8. Subscriptions [board]
1. **Monetize with Play → Products → Subscriptions → Create**: product ID **`pro`**, name "RoadPrint Pro". Product IDs can never be reused: type carefully.
2. Base plan `monthly`: auto-renewing, 1 month, $4.99. Base plan `yearly`: auto-renewing, 1 year, $39.99. Use **price templates / local prices**. **Activate** both.
3. Offer on `yearly`: free trial 7 days, eligibility **New customer acquisition** → Activate.
4. Then B5.

### C9. Production [board]
1. After C6: **Dashboard → Apply for production** → answer the questionnaire (how you tested, feedback, readiness). Review: a few days. If rejected, the 14 days can restart.
2. Store listing (agents upload it, Part D): icon 512×512, feature graphic 1024×500, 2–8 phone screenshots, short (≤ 80) and full (≤ 4,000) description, category, contact.
3. **Production → Create release** → **staged rollout** (10 % → 50 % → 100 %). Halt if Android vitals approach 1.09 % user-perceived crash rate or 0.47 % ANR rate.
4. Production releases stay manual, by the board (same rule as App Store submission).

---

## Part D. Agent access

Replaced by [AGENT_STORE_ACCESS.md](AGENT_STORE_ACCESS.md) (board, 2026-12-03: work locally, no CTO review). One App Store Connect API key, one Google service account and one RevenueCat API v2 key, stored under the same env var names on this PC, in Paperclip and in GitHub, so an agent here or in Paperclip can edit all three.

---

## Part E. Secrets checklist

| Secret | Where | Created in | Status |
|---|---|---|---|
| `ASC_KEY_ID`, `ASC_ISSUER_ID`, `ASC_KEY_P8`, `APPLE_TEAM_ID`, `MATCH_*`, `BETA_CONTACT_*` | GitHub | ROA-15/16 | Exists |
| `REVENUECAT_PUBLIC_KEY` (iOS, `appl_`) | GitHub | B1 | Exists |
| `CLOUDKIT_MANAGEMENT_TOKEN` | GitHub | ROA-114 | Exists |
| `ANDROID_UPLOAD_KEYSTORE_B64`, `_PASSWORD`, `ANDROID_UPLOAD_KEY_ALIAS`, `ANDROID_UPLOAD_KEY_PASSWORD` | GitHub | C4 | New |
| `ASC_KEY_ID`, `ASC_ISSUER_ID`, `ASC_KEY_P8`, `ASC_APP_ID` (agents' key) | This PC + Paperclip | Part D | New |
| `PLAY_SERVICE_ACCOUNT_JSON` (`roadprint-agent`), `PLAY_PACKAGE_NAME` | This PC + Paperclip + GitHub | Part D | New |
| `REVENUECAT_ANDROID_KEY` (`goog_`) | GitHub | B5 | New |
| `REVENUECAT_API_KEY` (`sk_`, v2), `REVENUECAT_PROJECT_ID` | This PC + Paperclip | Part D | New |
| `revenuecat-play` JSON | RevenueCat dashboard only | B3 | New |
| Upload keystore offline copy | Board's password manager + USB | C4 | New |

Never paste any of these into an issue, PR, chat or log.

---

## Part F. Launch checklists

**iOS 1.0**
- [ ] A1 paid agreement Active, EU trader status, Small Business Program
- [ ] A2 both subscriptions Ready to Submit; server notifications URL set
- [ ] A3 entitlement `pro` has both products; offering current
- [ ] A4 sandbox buy + restore pass (build 21, or a newer `tester_pro=false` build)
- [ ] A5 CloudKit Production schema; restore test; real drive
- [ ] A6 submitted with both subscriptions attached; manual release; Release pressed

**Android 1.0**
- [ ] C1–C2 account verified, merchant account live
- [ ] C3–C5 app created, upload key in secrets, first internal build installed
- [ ] Part D keys in place; the agents' store-access check passes
- [ ] B3–B6 RevenueCat credentials valid, RTDN test received, products in `pro` and the offering, license-tester purchase/renew/cancel/restore pass
- [ ] C6 ≥ 12 testers × 14 days; C7 forms submitted; C9 production access granted
- [ ] Listing complete; paywall and FAQ say Pro is per store; staged rollout with halt thresholds

## Sources (checked 2026-12-03)
- RevenueCat: [Google Play service credentials](https://www.revenuecat.com/docs/service-credentials/creating-play-service-credentials), [Google real-time developer notifications](https://www.revenuecat.com/docs/platform-resources/server-notifications/google-server-notifications), [API keys and authentication](https://www.revenuecat.com/docs/projects/authentication)
- Google Play: [testing requirements for new personal accounts](https://support.google.com/googleplay/android-developer/answer/14151465), [target API level requirements](https://support.google.com/googleplay/android-developer/answer/11926878), [Play Developer API getting started](https://developers.google.com/android-publisher/getting_started), [user permissions](https://support.google.com/googleplay/android-developer/answer/9844686)
- Repo status from Paperclip issues ROA-36, ROA-81, ROA-97, ROA-99, ROA-121.
