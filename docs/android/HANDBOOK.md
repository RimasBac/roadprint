# RoadPrint on two platforms: handbook

- Date: 2026-12-02. Branch: `rp/android-parity` (PR #136, not yet merged into main).
- Read this before working on the Android app, on anything in `RoadPrintCore` that Android uses, or on any feature that must ship on both apps.
- Decisions behind it: [ADR 0007](../adr/0007-android-port.md) (Android app), [ADR 0009](../adr/0009-shared-feature-architecture.md) (one feature, two apps), AGENTS.md §7 and §7.9.

## 1. Where things stand

| Area | State |
|---|---|
| Feature parity with iOS | Done for every screen except Pro purchases. The batch list is in [PARITY_PLAN.md](PARITY_PLAN.md), the iOS reference in [PARITY_SPEC.md](PARITY_SPEC.md) |
| Pro on Android | Not sold yet (B6). Pro features show "Pro isn't available". Debug builds can switch Pro on (§6) |
| Google Play | Package `com.roadprint.app`. The first internal-testing bundle (1.0.0, versionCode 54) was uploaded by the board on 2026-12-02, signed by hand with the board's upload key. See [PLAY_RELEASE.md](PLAY_RELEASE.md) and [PLAY_STORE.md](PLAY_STORE.md) |
| iOS on the core types | Six "no visible change" swaps are done (board exception, 2026-12-02). Four twin pairs remain in `Tools/ci/twins.json` |
| Android on the typed contract | Every core result is decoded into `@Serializable` classes, except the Terrain render layout (§4.3) |

## 2. Repository map

| Path | What |
|---|---|
| `RoadPrintCore/` | The shared Swift core (Foundation only). Display types both apps draw from: `Trip/TripDisplay.swift`, `Cards/ShareCardDisplay.swift`, `Trip/MyMapDisplay.swift`, `Cards/CardVideo.swift`, `Cards/TerrainRibbonRuns.swift`, plus the Print and Terrain engines |
| `android/core-android/` | Swift package `RoadPrintCoreAndroid`. `AndroidCore` (plus `PrintCardFacade.swift` and `TerrainCardFacade.swift`) exposes the core as JSON in and out. `RoadPrintCoreJNI/JNIExports.swift` holds the JNI shims, including `JNIMeasurer`, which calls Kotlin `Core.ink` to measure Print-card text with the app's fonts. Builds `libRoadPrintCoreJNI.so` with the Swift SDK for Android |
| `android/app/` | The Kotlin/Compose app, package code `com.rimasbac.roadprint` (namespace), applicationId `com.roadprint.app`. `core/` (Core.kt externals, CoreRepo.kt, `contract/` typed classes), `ui/` (screens), `share/` (cards, video, Print, Terrain), `design/` (generated tokens, components, road signs), `recording/` (foreground service) |
| `android/contract/` | Contract fixtures: the facade's JSON for every operation on fixed inputs (§4.1) |
| `android/strings/map.json` | How each Android string maps to the iOS String Catalog (§4.2) |
| `android/scripts/` | `smoke-test-app.sh` (CI emulator test with screenshots), `store-screenshots.sh` (Play screenshots), `collect-native-libs.py` |
| `fastlane/metadata/android/en-US/` | The Play listing: title, descriptions, release notes, icon, feature graphic |
| `Tools/strings/` | `gen-android-strings.mjs`: strings.xml from the String Catalog |
| `Tools/ci/twins.json`, `check-twins.mjs` | The twin guard (§4.4) |
| `Tools/design/play-graphics.py` | Play icon and feature graphic |
| `Tools/fixtures/make-sample-trips.py` | A GPX of 22 made-up trips on real US routes, to import on a phone |

## 3. Build, test and release

**Android is built and tested on the board's PC** (board, 2026-12-07): GitHub Actions builds iOS only, because iOS needs macOS runners and the board has no Apple silicon. Set up WSL2 Ubuntu 24.04 once with `bash android/scripts/setup-local.sh`, then `bash android/scripts/build-local.sh` (unit tests and the debug APK), `--test` (unit tests only) or `--release [--tester-pro] [--upload alpha]` (the signed Play bundle, optionally uploaded). Outputs go to `android/build/local/`. The agents' server has no Android SDK. In GitHub, `android-core-facade` still checks the core contract on PRs (a Linux `swift test`, no app build); `android-app.yml` is manual only, a fallback.

| Workflow | Runs | Notes |
|---|---|---|
| `android-app.yml` (manual only, fallback) | `unit` (JVM tests, the contract first) → `native` (Swift for Android, arm64-v8a + x86_64) → `apk` (debug APK + emulator smoke test, screenshots artifact) | The emulator uses `-gpu guest`: the host SwiftShader path crashed the emulator on the full My map screen. `unit` retries Gradle once, because cold caches sometimes fail to resolve the Kotlin plugin |
| `android-app.yml` with input `release=true` | Also `release` (signed AAB, artifact `roadprint-release-aab`) and `store-screenshots` (1080 × 1920 on a Nexus 5X emulator, artifact `play-store-screenshots`) | Manual only, like TestFlight: board or CTO, once per finished milestone |
| `android-core-facade.yml` | Linux `swift test` of the facade, the contract fixture test included. Uploads `contract-fixtures` | Cheap; also runs when `RoadPrintCore/**` changes |
| `core-tests.yml` | `Tools/ci/check.sh --static` (generators, twin guard) and core tests | The twin guard reads `twin-ok:` from the PR body |
| `ios-build.yml` | macOS build, unit and UI tests; `evidence=targeted` with a `test_filter` for screenshots | macOS minutes are rationed; the full `routine` run exceeds the 45-minute job limit, so use targeted evidence |

The fallback, from the server: `~/.local/bin/gh workflow run android-app.yml -R RimasBac/roadprint --ref <branch> [-f release=true]`. Read results with `gh run list` and `gh run view <id> --log-failed`. Stream artifacts with `gh api .../artifacts/<id>/zip` and don't save them on the server, whose disk is small.

Signing for Play: the upload key belongs to the board and is kept offline. It's never in the repo or on the server. CI signs only when the four `ANDROID_UPLOAD_*` secrets exist (PLAY_RELEASE.md §2). Until then, CI bundles are unsigned and the board signs them with `jarsigner`. The version code comes from the CI run number (`ROADPRINT_VERSION_CODE`), and each upload needs a higher one.

## 4. How a shared feature is built (ADR 0009)

1. **Core first.** Rules, display values and screen state go into a `Codable` display type in `RoadPrintCore`, with Swift Testing tests. Apps only turn values into words and draw them (AGENTS.md §7.9).
2. **Facade.** Expose it from `AndroidCore` (JSON via `Self.encoder`, dates as epoch ms), add the `@_cdecl` shim, the Kotlin `external fun` and a `CoreRepo` method, and add a Linux test.
3. **Contract.** Regenerate the fixtures (§4.1) and update the Kotlin class in `core/contract/`.
4. **Strings.** Add them to the iOS String Catalog, map them in `android/strings/map.json`, and run the generator (§4.2).
5. **Both apps.** iOS view plus Android screen. Screenshots from both. Update SCREENS.md and PARITY_SPEC.md if a screen changed.
6. The PR template has this checklist; the issue form `.github/ISSUE_TEMPLATE/feature.yml` splits a feature into core, iOS and Android parts.

### 4.1 Contract fixtures

`android/core-android/Tests/AndroidCoreTests/ContractFixtureTests.swift` calls 16 facade operations on fixed inputs: a fixed clock 2026-06-10T12:00Z, fixed trip IDs, the I-80 sample, and a fixed-advance text measurer. IDs become `<id-N>`. The test compares the output with `android/contract/fixtures/*.json`. The JVM test `ContractFixturesTest.kt` decodes the same files strictly (`ignoreUnknownKeys = false`), so a field added, renamed or dropped on either side fails CI.

To accept a change: take the `contract-fixtures` artifact from the `android-core-facade` run (or run with `CONTRACT_OUTPUT_DIR=<dir>`), review the diff, copy it into `android/contract/fixtures/`, and update the Kotlin classes. Trip IDs must stay fixed, because the privacy trim depends on the ID.

### 4.2 Android strings are generated

`node Tools/strings/gen-android-strings.mjs` writes `android/app/src/main/res/values/strings.xml` from `App/Localizable.xcstrings` and `android/strings/map.json`. Never edit strings.xml by hand: check.sh regenerates it and fails on any difference. Each map entry is one of these:

- `{"ios": "<catalog key>"}`: the iOS text as it is.
- `{"ios": …, "android": "<text>"}`: Android wording, for example "phone" for "iPhone".
- `{"android": …, "why": …}`: Android only.

The generator fails on a catalog key that no longer exists, an override equal to the iOS text, a placeholder mismatch, or the words iPhone, iOS, iCloud or App Store. It lists iOS strings Android lacks, and `iosOnly` records the deliberate ones. Some iOS strings aren't in the catalog yet (the recovery sheet); their map entries say so.

### 4.3 Typed contract on Android

`core/contract/*.kt` mirrors the Swift types field for field. `CoreRepo` and every renderer use them. **Gap:** `terrainRender` returns an untyped dictionary (`TerrainCardFacade.swift`), so `TerrainCardArt` still reads JSON. Typing it needs a Swift `Codable` layout type, a fixture and a Kotlin class.

### 4.4 Twin guard

`Tools/ci/twins.json` lists logic that still exists both in the iOS app and in the core. A PR that changes one side only fails `core-tests`, unless its body has a line `twin-ok: <reason>`. Four pairs remain:

- Share-card chips and stats (iOS builds them from a formatted altitude string).
- The My map subtitle and states (would need `MyMapDisplay.make`).
- My map card label choice (iOS `CGRect.intersects` is strict; the core counts touching boxes).
- `TripFormatting.distance` (MeasurementFormatter).

Remove a pair when iOS adopts the core type. An empty list means the apps have converged.

## 5. Android specifics worth knowing

- **Recording:** a foreground service of type `location` with while-in-use permission only. Start Trip starts it from the visible app. There's no background-location permission, and none should be added (Play policy, PLAY_STORE.md §5).
- **Storage:** `FileTripStore` (core), one JSON file per trip in app storage. `allowBackup=false`: Android has no cloud copy; export and import move trips (ADR 0008 is still a proposal).
- **Network:** only the Terrain tiles (ADR 0006), through `share/TerrainTiles.kt`, with a 200 MB cache that Delete all data purges.
- **Blur:** iOS `blur(radius: r)` is a Gaussian with σ ≈ r, while Android `BlurMaskFilter(radius)` has σ ≈ 0.577·radius + 0.5. Always use `share/ShareKit.kt` `gaussian(sigma)`.
- **Layouts:** `design/Fit.kt` has `FitsOr` (iOS ViewThatFits), `FitRow`, `ShrinkText` (minimumScaleFactor), the `TextScale` thresholds (XXL 1.3, accessibility 1.5, accessibility3 1.8) and `reduceMotion()`.
- **Debug intent extras** (debug builds only): `rp.importSample`, `rp.previewSample`, `rp.tab drive|map|you|alltrips`, `rp.pro true|false`, `rp.mapParts <bits>`.
- **Sample data:** `python3 Tools/fixtures/make-sample-trips.py out.gpx`, then You → Your data → Import trips on the phone.

## 6. Pro on Android

Pro is always off in Play builds. In debug builds: `adb shell am start --ez rp.pro true -n com.roadprint.app.debug/com.rimasbac.roadprint.ui.MainActivity` (until the app closes). B6 needs, from the board: a Play payments profile, the `pro` subscription with `monthly` and `yearly` base plans, RevenueCat set up for Android, and the SDK key as a secret (PLAY_STORE.md §6). Then agents build the paywall, purchase, restore and gating. Testers then get Pro through Play license testing or promo codes.

## 7. Open items

1. Merge PR #136 into main through the normal review (CTO review, integration).
2. B6 Pro and billing (board inputs above).
3. Type the Terrain render layout (§4.3).
4. iOS adopts the four remaining twins (§4.4); each needs a behaviour decision.
5. Play: the four upload-key secrets in GitHub, the App content forms, closed testing with 12 testers for 14 days (PLAY_STORE.md §1).
6. The privacy policy's Android section goes live only when `docs/privacy.html` reaches the published site.
7. Smaller parity items: large-text screenshots of the summary, and the centred lone Done button on a summary without a route.
