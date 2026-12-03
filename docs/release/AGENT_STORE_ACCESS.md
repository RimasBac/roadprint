# Connecting App Store Connect, Google Play and RevenueCat so agents can edit them

- Date: 2026-12-03. Board decision (2026-12-03): work locally, no CTO review for this setup. The Google Play account is open and paid, started early because Apple's verification is slow.
- Goal: an agent **here** (Claude Code on this PC) or **in Paperclip** (the server) can read and change store data through the official APIs, using keys only the board creates.
- Release steps per store (agreements, subscriptions, testing, submission) are in [RELEASE_SETUP.md](RELEASE_SETUP.md). This page is only about access.

## Status (2026-12-03): connected

| Service | Agent identity | Values | Check |
|---|---|---|---|
| App Store Connect | Team key `roadprint-agents`, App Manager | `ASC_KEY_ID=8SP4RHFLZR`, `ASC_ISSUER_ID=692742ac-dd75-46fa-bb2c-a493f15efcfc`, `ASC_APP_ID=6832530552` | OK. Agreements, bank and tax Active (DSA trader status in review). App Free in all 175 territories; both subscriptions available everywhere, review screenshot uploaded, `READY_TO_SUBMIT` (2026-12-03) |
| Google Play | `roadprint-agent@roadprint-play.iam.gserviceaccount.com`, Play Console **Admin** | Cloud project `roadprint-play` (Play Developer, Reporting and Pub/Sub APIs on), `PLAY_PACKAGE_NAME=com.roadprint.app` | OK. No subscriptions yet |
| RevenueCat | V2 secret key `roadprint-agents`: project configuration and customers read & write, charts read, IAM none | `REVENUECAT_PROJECT_ID=projc3393c48` | OK. `pro` has both App Store products; current offering `defaults` with `$rc_monthly`, `$rc_annual`. No Play Store app yet: the Android app (PR #137) sells Pro once the Play subscription `pro`, the RevenueCat Play Store app and the `REVENUECAT_ANDROID_KEY` secret exist |

- **This PC:** all variables are set for the Windows user. `ASC_KEY_P8` and `PLAY_SERVICE_ACCOUNT_JSON` hold **paths** to the files in `C:\Users\Lenovo\Documents\Projects\roadprint-keys\` (outside the repo, next to `roadprint-upload.jks`); `Tools/stores/storeauth.py` accepts a path or the file text. `REVENUECAT_API_KEY` was stored with `Tools/stores/set-secret-env.ps1` (hidden prompt). Restart the Claude app so new sessions see them.
- **Paperclip:** done. All eight are company secrets (the three keys hold the file **contents**, checked by SHA-256 against the local files) and are attached in project **RoadPrint iOS v1 → Configuration → Env** as organization-secret references, version `latest`. That editor only stores changes after **Save** in its "Unsaved changes" bar.
- **GitHub:** the Android release build on `rp/android-parity` (`android-app.yml`, input `release`) needs `ANDROID_UPLOAD_KEYSTORE_B64`, `ANDROID_UPLOAD_KEYSTORE_PASSWORD`, `ANDROID_UPLOAD_KEY_ALIAS` (`upload`) and `ANDROID_UPLOAD_KEY_PASSWORD`. Not set yet. `PLAY_SERVICE_ACCOUNT_JSON` only once a workflow uploads to Play; `REVENUECAT_ANDROID_KEY` once the Play app exists in RevenueCat.

## How it fits together

```
                 ┌──────────────── you create 3 keys (once) ────────────────┐
                 │                                                          │
  App Store Connect API key (.p8)   Google service account (.json)   RevenueCat API v2 secret key (sk_)
                 │                                                          │
                 └──── stored under the same env var names in 3 places ─────┘
                       1. this PC (Windows user env vars)  → Claude Code here
                       2. Paperclip company secrets         → Paperclip agents
                       3. GitHub Actions secrets            → CI builds/uploads
```

Agents read the keys from environment variables and call the APIs through scripts or fastlane. **A key never appears in chat, an issue, a PR, a file in the repo or a log.** You never paste a key to an agent; you put it in the env var yourself.

**Standard names (use exactly these everywhere):**

| Env var | Value |
|---|---|
| `ASC_KEY_ID` | App Store Connect API key ID (10 characters) |
| `ASC_ISSUER_ID` | Issuer ID (UUID, top of the Integrations page) |
| `ASC_KEY_P8` | The whole text of the `AuthKey_XXXX.p8` file |
| `ASC_APP_ID` | RoadPrint's numeric Apple ID (App Store Connect → App Information) |
| `PLAY_SERVICE_ACCOUNT_JSON` | The whole text of the service account `.json` file |
| `PLAY_PACKAGE_NAME` | `com.roadprint.app` (Play only; Apple and RevenueCat iOS use `com.rimasbac.roadprint`) |
| `REVENUECAT_API_KEY` | RevenueCat API v2 secret key (`sk_…`) |
| `REVENUECAT_PROJECT_ID` | RevenueCat project ID (in the dashboard URL: `/projects/<id>/…`) |

`ASC_KEY_ID`, `ASC_ISSUER_ID` and `ASC_KEY_P8` already exist as **GitHub** secrets for TestFlight. GitHub never shows a secret again, so for agents you make a **new** key (step 1); the CI key stays as it is.

---

## Step 1. Apple: App Store Connect API key for agents [you, 5 min]

1. appstoreconnect.apple.com → **Users and Access → Integrations → App Store Connect API → Team Keys → +** (Generate API Key).
2. Name `roadprint-agents`. Access: **App Manager**.
   - App Manager covers: app info and version texts, screenshots, pricing and availability, in-app purchases and subscriptions (prices, intro offers, review screenshots), TestFlight builds and testers, age rating, submitting a version for review, replying to reviews.
   - Choose **Admin** instead only if agents should also manage users and certificates. Not needed: CI signing already has its own key.
3. **Download API Key** → `AuthKey_XXXXXXXXXX.p8`. Apple lets you download it **once**. Put a copy in your password manager.
4. Note the **Key ID** (in the table) and the **Issuer ID** (above the table).
5. App Store Connect → RoadPrint → **App Information** → note the **Apple ID** (a number) → `ASC_APP_ID`.

**Still manual in the Apple web UI (no API exists):** Paid Apps Agreement, bank, tax, EU trader status, Small Business Program, **App Privacy answers**, creating a new app record, CloudKit schema deploy. Agents prepare the exact answers (as in `fastlane/metadata/APP_PRIVACY.md`); you click.

## Step 2. Google: service account for agents [you, 15 min]

### 2a. Check the Play account
1. play.google.com/console → **Settings → Developer account → Account details**: identity verification **complete**, account type (personal), and that it's the project's Google account. If verification is still pending, you can do 2b–2d now; some pages stay locked until it finishes.
2. **Setup → Payments profile**: create it (bank, tax W-8BEN). Needed before subscriptions.
3. **The app exists** (created 2026-12-02): *RoadPrint*, package **`com.roadprint.app`**, release 1.0 on Internal testing. The package name is fixed. Store texts and graphics are on branch `rp/android-parity` (`fastlane/metadata/android/en-US/`, `docs/android/PLAY_RELEASE.md`).

### 2b. Google Cloud project and APIs
1. console.cloud.google.com → project picker → **New project** `roadprint-play` (use the same Google account).
2. **APIs & Services → Library** → enable:
   - **Google Play Android Developer API** (listings, tracks, releases, subscriptions, data safety, reviews, orders)
   - **Google Play Developer Reporting API** (crash and ANR rates)
   - **Cloud Pub/Sub API** (RevenueCat's purchase notifications, step 3)

### 2c. Service account and key
1. **IAM & Admin → Service Accounts → Create service account** → name `roadprint-agent` → Create and continue → **skip roles** (Play permissions are given in Play Console, not here) → Done.
2. Open it → **Keys → Add key → Create new key → JSON** → a `.json` file downloads. Copy it to your password manager.
3. If Google blocks key creation (`iam.disableServiceAccountKeyCreation`), that's an organisation policy; a personal Google account normally doesn't have it.

### 2d. Give it access in Play Console
1. Play Console → **Users and permissions → Invite new users** → email = the `client_email` from the JSON (`roadprint-agent@roadprint-play.iam.gserviceaccount.com`).
2. **Account permissions.** For "agents can edit everything", tick **Admin (all permissions)**. That includes production releases, refunds and inviting users.
   A tighter set that still covers all store data, if you prefer: View app information; View financial data; Manage orders and subscriptions; Manage store presence; Release to production, exclude devices, and use Play App Signing; Release apps to testing tracks; Manage testing tracks and edit tester lists; Manage policy declarations; Reply to reviews.
3. **Invite user.** New permissions can take a while to work (up to ~24–36 h in practice).

**Still manual in Play Console (no API):** creating the app, the **first AAB upload**, payments profile, most **App content** forms (content rating, target audience, ads, foreground-service video; the **Data safety** form *can* be sent by API), applying for production access after the closed test, account/identity settings.

**RevenueCat needs its own Google service account** with four permissions; that's RELEASE_SETUP.md B3. Don't reuse `roadprint-agent` for it: if one key leaks you revoke one thing.

## Step 3. RevenueCat: API v2 secret key [you, 5 min]

1. app.revenuecat.com → project **RoadPrint** → **API keys → + New** (secret API key).
2. Name `roadprint-agents`, version **V2**, permissions:
   - **Project configuration: Read & write** (apps, products, entitlements, offerings, packages)
   - **Customer information: Read & write** if agents may grant Pro / look up drivers by Support ID; **Read only** if granting and deleting stay with you
   - **Charts & metrics: Read**
   → **Generate**. Copy the `sk_…` key into your password manager.
3. Note the **project ID** from the URL → `REVENUECAT_PROJECT_ID`.
4. **Android app in RevenueCat** (needed once there's a Play app): Apps → + New → Play Store → `com.roadprint.app` → upload RevenueCat's service-account JSON → RTDN topic. Steps in RELEASE_SETUP.md B3–B5. After that, agents can create the Android products and attach them to `pro` through the API.

## Step 4. Put the keys where agents can read them [you]

### 4a. This PC (Claude Code here)
Run in PowerShell. Each command reads the value from the downloaded file or prompts you, so the key is never shown on screen or in history:

```powershell
[Environment]::SetEnvironmentVariable("ASC_KEY_P8", [IO.File]::ReadAllText("$HOME\Downloads\AuthKey_XXXXXXXXXX.p8"), "User")
```
```powershell
[Environment]::SetEnvironmentVariable("PLAY_SERVICE_ACCOUNT_JSON", [IO.File]::ReadAllText("$HOME\Downloads\roadprint-play-xxxx.json"), "User")
```
```powershell
[Environment]::SetEnvironmentVariable("REVENUECAT_API_KEY", [Net.NetworkCredential]::new("", (Read-Host "RevenueCat sk_ key" -AsSecureString)).Password, "User")
```
The non-secret ones:
```powershell
[Environment]::SetEnvironmentVariable("ASC_KEY_ID", "XXXXXXXXXX", "User"); [Environment]::SetEnvironmentVariable("ASC_ISSUER_ID", "xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx", "User"); [Environment]::SetEnvironmentVariable("ASC_APP_ID", "1234567890", "User"); [Environment]::SetEnvironmentVariable("PLAY_PACKAGE_NAME", "com.roadprint.app", "User"); [Environment]::SetEnvironmentVariable("REVENUECAT_PROJECT_ID", "projxxxxxxxx", "User")
```
Then:
1. Delete the `.p8` and `.json` from Downloads (the password manager has them).
2. **Quit and reopen the Claude app** so new sessions see the variables.
3. Optional, RevenueCat's own MCP server for Claude Code (signs in with OAuth, so no key is written to a config file). In a terminal: `claude mcp add --transport http revenuecat https://mcp.revenuecat.ai/mcp`, then run `claude`, type `/mcp`, pick *revenuecat* and sign in.

User env vars are stored unencrypted in your Windows profile and every program you run can read them. That's the trade-off for local agents; keep the PC's login locked.

### 4b. Paperclip (agents on the server)
Same mechanism as `GH_TOKEN` today: a **company secret** bound to the **RoadPrint project** as an env var.
1. Paperclip → Company → **Secrets → New secret**: name `ASC_KEY_P8`, value = paste the file text. Repeat for `PLAY_SERVICE_ACCOUNT_JSON` and `REVENUECAT_API_KEY`.
2. Project **RoadPrint** → environment / secret bindings → bind each as `env.ASC_KEY_P8`, `env.PLAY_SERVICE_ACCOUNT_JSON`, `env.REVENUECAT_API_KEY`.
3. The non-secret ones (`ASC_KEY_ID`, `ASC_ISSUER_ID`, `ASC_APP_ID`, `PLAY_PACKAGE_NAME`, `REVENUECAT_PROJECT_ID`) can be plain project env vars or secrets; either works.
4. Next agent run picks them up. Paste values only into the Paperclip form, never into an issue comment.

### 4c. GitHub Actions (CI)
Only needed for Android CI uploads later: `PLAY_SERVICE_ACCOUNT_JSON` (GitHub → Settings → Secrets and variables → Actions). The iOS secrets already exist.

## Step 5. Check the connection

Run the read-only check (or ask Claude here to *"check store access"*):

```powershell
python Tools/stores/check.py
```

It prints one block per service and never prints a key:

| Status | Meaning |
|---|---|
| `OK` | Key works and the data looks right |
| `WARN` | Key works, something is still to do (e.g. no Play app yet, `ASC_APP_ID` not set: it prints the ID for you) |
| `FAIL` | Key rejected or something is broken (e.g. `pro` entitlement has no products). The line says what to fix |
| `SKIP` | That service's env vars aren't set yet |

What it reads:
- **Apple:** the app (finds `ASC_APP_ID` by bundle ID if unset) and every subscription with its state (`READY_TO_SUBMIT`, `APPROVED`…).
- **Google:** gets an access token (proves the key), then the app's subscriptions and base plans. Before the app exists or has its first AAB it shows `WARN app … not found`, which is expected.
- **RevenueCat:** apps, the products attached to `pro`, and the current offering's packages. This covers the ROA-99 check "both products attached to `pro`".

On Paperclip agents run `python3 Tools/stores/check.py`. It works without extra packages (it signs with `openssl` when the `cryptography` package is missing). Offline tests: `python3 -m unittest discover -s Tools/stores -p 'test_*.py'` (also part of `Tools/ci/check.sh`).

Edit scripts (`asc.py`, `play.py`, `revenuecat.py`) come next and reuse `Tools/stores/storeauth.py`.

---

## What agents can do once connected

| | App Store Connect (API key) | Google Play (service account) | RevenueCat (sk_ key) |
|---|---|---|---|
| Store texts, keywords, release notes | ✓ | ✓ | — |
| Screenshots, icon, feature graphic | ✓ | ✓ | — |
| Builds and testers | TestFlight builds, groups, testers | Upload AAB to any track, tester lists | — |
| Subscriptions, prices, offers | ✓ create and edit, review screenshot | ✓ subscriptions, base plans, offers, prices | Products, entitlement `pro`, offerings, packages |
| Submit / release | Submit a version for review; release | Releases on any track, staged rollout, halt | — |
| Policy forms | Age rating ✓ · App Privacy ✗ (web only) | Data safety ✓ · other App content ✗ | — |
| Reviews, refunds, customers | Reply to reviews | Reply to reviews, refund/cancel orders | Look up, grant Pro, delete customer |
| Health | Sales and finance reports | Crash and ANR rates (Reporting API) | Revenue, trials, churn charts |
| Never possible by API | Agreements, bank, tax, new app record, App Privacy | New app, first upload, payments, most App content forms, production-access application | Account and billing settings |

## Rules for agents using these keys

1. **Ask the board in chat or on the issue before:** submitting for review, any production release or rollout change, changing a price, refunding, granting or deleting a customer, deleting a product, inviting a user. Everything else (texts, screenshots, test tracks, drafts) agents may do and then report what changed.
2. Never print, log, commit or echo a key, a JWT or an access token. Write temp key files only to the OS temp folder and delete them after the call.
3. Prefer repo files as the source: store texts live in `fastlane/metadata/` (iOS `en-US/`, Android `android/en-US/`); an agent changes the file and pushes from it, so git keeps the history.
4. If a key may have leaked: Apple → revoke the key in Integrations; Google → delete the key on the service account; RevenueCat → revoke on API keys. Then make a new one and replace it in all three places.
5. Rotate: RevenueCat and Google keys yearly, Apple key when someone with access leaves.
