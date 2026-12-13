# Android app 0.1: record a trip and see it

- Date: 2026-11-30. Status: revision 2, after a Goldfish review (zoom-out and codebase details, [reviews/android-app-0.1/](reviews/android-app-0.1/)). **Revision 2 below overrides the plan where they differ.**
- Owner: the board, implemented in a local session (as in Phase 0).
- Builds on: [ADR 0007](../adr/0007-android-port.md) (shared Swift core); [the Phase 0 spike](android-phase0-spike.md), whose CI results all passed ([SPIKE_REPORT](../android/SPIKE_REPORT.md)), with the phone run still pending; and [PLAN.md](../android/PLAN.md) Phases 1–2.
- Decision: the board asked to keep porting and get an installable APK. This document narrows Phases 1–2 to the smallest app worth installing.

## Overview

Android app 0.1 is a debug APK a driver can install, record a real trip with, and look at afterwards. It is not a store release. Everything that decides something runs in the shared Swift core:
- which GPS fixes to keep;
- the recording state machine;
- processing (cleaning, places, trim, main road);
- storage;
- the map scene;
- display values.

Kotlin feeds GPS fixes in and draws what comes out.

## Problem Statement

The spike shows that the core runs on Android, but nothing yet lets a person use RoadPrint on an Android phone. The next useful step is the core loop of the product (plan §4.2–4.3): Start Trip → drive → End Trip → see the route, the distance and the places. This also produces the real-phone numbers the spike still needs (PLAN.md Q10), because the same phone runs the app.

## Goals

1. **Record:** Start Trip / End Trip, with a foreground location service started from the visible app (no background-location permission), and the "Recording · tap End when parked" state.
2. **Process and store** in the core. A new `FileTripStore` (one export-format JSON file per trip) implements the existing `TripStore` protocol. The core's `TripRecorder`, `LocationFixPolicy` and `TripProcessor` do the work, as on iOS.
3. **See:** a trips list, and a trip detail screen with the route drawn from the core's `MapScene`, plus distance, moving time, places and main road. All values come from the core in the driver's unit (km or mi).
4. **Test without driving:** a debug-only "Add sample trip" imports the I-80 fixture through the same processing.
5. **Ship an APK from CI:** debug build with both ABIs, plus an emulator smoke test that records screenshots.

## Non-Goals

- Store release, signing keys, Play Console (PLAN.md: after the iOS launch).
- My Map / heatmap, share cards, terrain, video, Pro and purchases, backup, export/import UI, badges, onboarding, the unfinished-trip ("forgot to tap End") prompt, the elevation chart. Phase 2 and later.
- Custom fonts and full localisation. 0.1 uses the system font and a hand-written English `strings.xml`. Generating strings from `Localizable.xcstrings` comes next.
- Tablets and landscape: phone portrait layout only. Large screens just stretch.
- Removing the Phase 0 spike: that waits for the board's decision after the phone run.

## Proposed Architecture

```
RoadPrintCore (Swift, Foundation only)
  + FileTripStore          new: TripStore over a folder of <uuid>.json files (export format)
        ▲
android/core-android (Swift package "RoadPrintCoreAndroid")
  ├─ AndroidCore           plain Swift facade: one object per app process; sync wrappers
  │                        over the TripRecorder/TripStore actors; JSON in, JSON out. Tested on Linux.
  ├─ CJNI                  module map over <jni.h>
  └─ JNIExports            libRoadPrintCore.so: thin JNI shims over AndroidCore
        │
android/app (Kotlin, Jetpack Compose, package com.rimasbac.roadprint)
  ├─ Core.kt               external funs; JSON ↔ Kotlin data classes (org.json)
  ├─ RecordingService      foreground service (type location): LocationManager GPS → batches → Core.addFixes
  ├─ ui/                   Record, Trips, TripDetail (MapCanvas), You
  └─ design/Tokens.kt      generated from Design/tokens.json by Tools/design/gen-tokens.mjs
```

### Data flow

- **Recording.**
  1. The service requests a `Location` at least 3 s and 100 m apart. The distance filter matches iOS.
  2. It converts the altitude to sea level with `AltitudeConverterCompat` (Android reports altitude above the ellipsoid; ADR 0007). If the conversion fails, the altitude is dropped. A wrong altitude is worse than none.
  3. Every 10 fixes, or every 60 s, it sends a JSON batch to `Core.addFixes`.
  4. Swift applies `LocationFixPolicy` (fixes from before this session are dropped), then `TripRecorder.record`.
- **End.** `Core.end(nowMs)` runs `TripRecorder.end`, then `TripProcessor.process` with the loaded indexes, then `store.save`. It returns the processed trip's ID. If processing fails, the raw points are kept, and processing is retried at the next `open`, mirroring iOS `TripProcessingService.processPending`.
- **Screens.** `Core.list(unit)` and `Core.detail(id, unit, width, height)` return display JSON. Distances are already converted to km or mi, and altitudes to m or ft. Place names and nouns come from `TripPlaceSummary`. The map comes from `MapSceneBuilder`. Kotlin turns the values into text with `strings.xml` and draws (AGENTS.md §7 rule 9).
- **Storage.** `<filesDir>/trips/<uuid>.json` uses the export schema and atomic replacement. At 20 buffered points or the next fix after 30 s, the store encodes the new points and reuses the saved array if the file still matches its last checkpoint. It writes one complete, compact JSON document each time. Restarting or replacing the file forces a fresh decode. Backgrounding and ending the trip also persist buffered fixes.

### Units

The default comes from `DistanceUnit.default(forRegionCode:)` with the phone's region. The You tab can switch it, and the choice is saved in `SharedPreferences`.

### Threading

JNI calls block until the Swift actor call finishes (a semaphore around a `Task`). Kotlin calls them from `Dispatchers.IO`. The service calls `addFixes` from its own worker thread.

## Alternatives Considered

### Alternative A: Room (SQLite) storage in Kotlin, as ADR 0007 drafted
*Rejected for 0.1:* it would put storage logic (dedupe, the active trip, append) in Kotlin. It would also add KSP, whose version must match the Kotlin version. A Swift `FileTripStore` keeps that logic in the shared core and is tested on Linux. The file format is the export contract, so ADR 0008's backup archive stays simple. Revisit if listing hundreds of trips gets slow. ADR 0007's storage row gets a note.

### Alternative B: Kotlin keeps the recording state and the fix filter
*Rejected:* it would duplicate `TripRecorder` and `LocationFixPolicy`, against AGENTS.md §7 rule 9.

### Alternative C: Fused Location Provider (Google Play services)
*Rejected for 0.1:* it adds a Google Play services dependency and needs those services on the device. `LocationManager` GPS gives what a driving recorder needs.

### Alternative D: Android Views instead of Compose
*Rejected:* Compose is the target UI (ADR 0007), and the spike's version risk is now settled by pinned versions (below).

## Risks & Mitigations

| Risk | Mitigation |
|---|---|
| Built-in Kotlin (AGP 9) vs the Compose compiler plugin version | Pin the Kotlin Gradle plugin 2.4.21 on the build classpath and the Compose plugin 2.4.21, so both match. CI shows a mismatch at once |
| The OEM kills the service mid-trip | The core's gap detection marks the trip partial at End (as designed). The app restarts the service on reopen if a trip is still recording |
| JNI blocking on Swift actors deadlocks | Calls come from Kotlin threads, never Swift concurrency threads. A test in the facade (Linux) runs every call from a plain thread |
| A large active-trip rewrite every 10 fixes | It is bounded (about 1 MB at 1,000 km). Measured on the phone; an append file comes later |
| The debug APK passes as the product | `applicationIdSuffix ".debug"`, label "RoadPrint (dev)", no Play upload |

## Detailed Implementation Plan

### Pinned versions
AGP 9.4.0; Gradle 9.6.0; JDK 17; Kotlin Gradle plugin and Compose compiler plugin 2.4.21; Compose BOM 2026.11.01; `androidx.activity:activity-compose` 1.13.0; `androidx.core:core-ktx` 1.19.1; `compileSdk`/`targetSdk` 36; `minSdk` 29; Swift 6.4.3 SDK for Android and NDK 30 (as in the spike).

### PR A: core `FileTripStore` (tests on Linux, no app changes)
1. `RoadPrintCore/Sources/RoadPrintCore/Recording/FileTripStore.swift`. `public actor FileTripStore: TripStore`, with `init(directory: URL) throws`, which creates the folder.
   - Files are `<uuid>.json`, using `ExportJSON` encoder and decoder.
   - `save` writes atomically (`Data.write(options: .atomic)`).
   - `allTrips` decodes every `*.json`, skipping unreadable files, sorted newest first by `createdAt`.
   - `activeTrip` is the newest trip with `status == .recording`.
   - `append` loads, appends points, sets `updatedAt`, and saves. It throws `tripNotFound`.
   - `delete` removes the file.
   - `deduplicate`: file names are IDs, so there are none.
2. `RoadPrintCore/Tests/RoadPrintCoreTests/FileTripStoreTests.swift`, in a temp folder:
   - save/load round trip (equal by fields);
   - `allTrips` order;
   - `activeTrip`;
   - `append` updates points and `updatedAt`;
   - `append` to a missing ID throws;
   - `delete`;
   - an unreadable file is skipped;
   - a new `FileTripStore` over the same folder sees the trips (persistence).

### PR B: `android/core-android` and the app

3. **`android/core-android/Package.swift`:** package `RoadPrintCoreAndroid`; dynamic library product `RoadPrintCore`. Note: it is called `RoadPrintCore` so the `.so` is `libRoadPrintCore.so`; the target is `RoadPrintCoreJNI`. Targets: `AndroidCore` (depends on `RoadPrintCore`), `CJNI` (system library), `RoadPrintCoreJNI` (depends on `AndroidCore` and `CJNI`), and the test target `AndroidCoreTests`.
4. **`Sources/AndroidCore/AndroidCore.swift`:** `public final class AndroidCore: @unchecked Sendable`. One instance, guarded by an `NSLock`. Sync helper `run<T>(_ body: @Sendable () async throws -> T) throws -> T` (a `Task` plus `DispatchSemaphore`). Methods, all returning `Data` (UTF-8 JSON) unless noted:
   - **`open(directory: String, places: Data, roads: Data, areas: Data) throws`:** loads the indexes, creates `FileTripStore(directory + "/trips")` and `TripRecorder`, calls `resumeIfNeeded`, then processes pending trips (ended, unprocessed, with points; iOS `needsProcessing`).
   - **`start() throws -> Data`:** `{"id", "startedAtMs"}`. It saves `sessionStartedAt = now` for `LocationFixPolicy`.
   - **`recording() throws -> Data`:** `{"id", "startedAtMs", "points"}`, or `{}` when nothing is recording.
   - **`addFixes(_ json: Data) throws -> Int`:** the input is `[{"lat", "lon", "alt"?, "t" (ms), "hAcc", "vAcc"?}]`. Builds `TrackPoint`s, filters with `LocationFixPolicy(sessionStartedAt:)` (`sessionStartedAt` is the trip's `createdAt` after a resume), calls `recorder.record`, and returns the number accepted.
   - **`end(atMs: Int64) throws -> Data`:** `recorder.end`, then process (on failure the raw points are kept), then save. Returns `{"id"}`.
   - **`list(unit: String) throws -> Data`:** `[{"id", "startedAtMs", "status", "distance", "places": [String]}]`. `distance` is in km or mi, from `summary.distanceMeters`. `places` is `TripPlaceSummary.headerNames(names(places))`. Newest first. Recording trips are skipped.
   - **`detail(id: String, unit: String, width: Double, height: Double) throws -> Data`:**
     - `{"id", "startedAtMs", "endedAtMs", "status", "distance", "movingSeconds", "elapsedSeconds", "gapCount", "places": [String], "placesNoun", "placeCount", "mainRoad": {"network", "ref"}?, "summitAltitude"?, "altitudeUnit", "scene"}`;
     - `scene` is the `MapScene` JSON from `MapSceneBuilder.build(input: MapSceneInput(trip:), places:, size:)`, or `null` when there is no route;
     - `summitAltitude` is in m (unit km) or ft (unit mi), rounded.
   - **`delete(id: String) throws`.**
   - **`importGPX(_ data: Data) throws -> Data`:** parse, build a `Trip` (recording, then ended at the last fix), process, save. Returns `{"id"}`.
   - Errors are `AndroidCoreError: Error, CustomStringConvertible` (`notOpen`, `badInput(String)`, `noTrip(String)`).
5. **`Sources/CJNI/{module.modulemap, shim.h}`:** as in the spike.
6. **`Sources/RoadPrintCoreJNI/JNIExports.swift`:** one `@_cdecl("Java_com_rimasbac_roadprint_core_Core_<name>")` per method, with byte arrays in and out, strings as `jstring` (`GetStringUTFChars`). Swift errors become a Java `RuntimeException`, as in the spike.
7. **`Tests/AndroidCoreTests/AndroidCoreTests.swift`** (Linux, Swift Testing). In a temp folder with the bundled data files (read through `PlaceIndex.bundled()` equivalents, from the core's `Resources` path relative to `#filePath`):
   - `open`, `start`, `addFixes` from the I-80 GPX converted to fixes, `end`, `list`, `detail` (scene present, places `UT`/`NV`/`CA` names, distance about 1,037 km and about 644 mi);
   - `importGPX`;
   - `delete`;
   - fixes older than the session are rejected;
   - a second `AndroidCore` over the same folder resumes an unended recording;
   - all calls made from a plain `Thread`.
8. **Gradle project rooted at `android/`** (module `:app` in `android/app/`; the spike under `android/spike` stays its own separate build):
   - **`android/settings.gradle.kts`, `android/build.gradle.kts`:**
     - plugins AGP 9.4.0 and `org.jetbrains.kotlin.plugin.compose` 2.4.21, both `apply false`;
     - `buildscript { dependencies { classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21") } }`;
     - `android/gradle.properties` with `android.useAndroidX=true` and `org.gradle.jvmargs=-Xmx3g`.
   - **`android/app/build.gradle.kts`:**
     - `namespace`/`applicationId` `com.rimasbac.roadprint`, with debug `applicationIdSuffix = ".debug"`;
     - compose enabled; versions as pinned; `abiFilters` arm64-v8a and x86_64;
     - `sourceSets.main.assets.srcDirs("../../RoadPrintCore/Sources/RoadPrintCore/Resources")`;
     - `sourceSets.debug.assets.srcDirs("src/debug/sampleAssets")`. CI copies `i80-slc-sac.gpx` there; the folder is gitignored;
     - dependencies: Compose BOM, `ui`, `material3`, `activity-compose`, `core-ktx`.
   - **`AndroidManifest.xml`:**
     - permissions `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_LOCATION`, `POST_NOTIFICATIONS`. No `ACCESS_BACKGROUND_LOCATION` and no `INTERNET`;
     - `<service android:name=".recording.RecordingService" android:foregroundServiceType="location" android:exported="false"/>`;
     - `MainActivity` as launcher;
     - label `@string/app_name` ("RoadPrint (dev)" in debug).
   - **`core/Core.kt`:** `object Core` with `System.loadLibrary("RoadPrintCore")` and the external funs. Plus `CoreRepo`, which calls them on `Dispatchers.IO`, parses JSON to data classes (`TripRow`, `TripDetail`, `SceneDraw`), and `open`s once from `Application.onCreate`, reading the assets.
   - **`recording/RecordingService.kt`:**
     - `startForeground` with an ongoing notification ("Recording · tap End when parked"; channel "recording", low importance);
     - `LocationManager.requestLocationUpdates(GPS_PROVIDER, 1000ms, 100f, listener, looper)`;
     - the altitude conversion as in Data flow;
     - a batch of 10, or a 60 s timer, sent to `CoreRepo.addFixes`;
     - `ACTION_STOP` flushes the batch and stops.
   - **`ui/`** (Compose, Material3, dark colour scheme from `Tokens`):
     - **`MainActivity`:** a bottom bar with Record, Trips and You.
     - **`RecordScreen`:**
       - idle: a big "Start Trip" button, plus the rule "Start before rolling. End after parking. Never use your phone while driving.";
       - recording: "Recording · tap End when parked", elapsed time, and the "End Trip" button;
       - permissions: fine location (while in use), then notifications on 33+, requested on Start;
       - End: stop the service (flush), then `CoreRepo.end`, then navigate to the detail.
     - **`TripsScreen`:** a `LazyColumn` of rows (date, distance with unit, places joined by " · "). Tap opens the detail.
     - **`TripDetailScreen`:** `MapCanvas` (Compose `Canvas` that scales scene coordinates to fit: outline rings in the border colour, recorded routes in the route colour at 3 dp, gap routes dashed, start/end areas as hollow circles, summit as a dot), then stats rows: distance, moving time (h:mm), places noun and count with names, main road, summit, and "Partially recorded" when `gapCount > 0`. A Delete action with confirmation.
     - **`YouScreen`:** a unit toggle (km/mi), the attribution (Natural Earth), the version, and in debug builds an "Add sample trip" button (`CoreRepo.importGPX` of the sample asset).
   - **`design/Tokens.kt`:** generated (item 9).
   - **`res/values/strings.xml`:** every user-facing string above. `res/values/themes.xml`: a no-action-bar Material theme.
9. **`Tools/design/gen-tokens.mjs`** (Modify): also write `android/app/src/main/kotlin/com/rimasbac/roadprint/design/Tokens.kt`, an `object Tokens` with the resolved night palette as `androidx.compose.ui.graphics.Color(0xFFrrggbb)` vals, named in lowerCamelCase from the token paths: `background`, `land`, `border`, `route`, `text`, `textSecondary`, `heat1`–`heat5`, `card`, `accentText`, `buttonPrimary` and so on (every colour token that is emitted to Swift). It's checked like the Swift output (`--check`).
10. **`.github/workflows/android-app.yml`** (Create). Triggers: `workflow_dispatch`, and `pull_request` on `android/app/**`, `android/core-android/**` and the workflow file. Jobs:
    - **`facade-linux`:** `swift:6.4.3-noble`, `swift test --package-path android/core-android`.
    - **`native`:** as the spike's `bridge` (Install NDK 30, the skip action with builds off, `swift sdk list` bundle ID), building `--product RoadPrintCore` for both ABIs with `--static-swift-stdlib`, then `collect-native-libs.py` (reused from `android/spike/scripts`), uploading `jniLibs`.
    - **`apk`** (needs `native`):
      1. Copy the libraries and the sample GPX.
      2. Run `gradle -p android :app:assembleDebug`.
      3. Smoke test on an API 34 x86_64 emulator:
         - install;
         - `pm grant` location and notifications;
         - launch with the debug extra `--ez rp.importSample true`, which imports the sample and opens its detail;
         - wait 10 s, take `screencap` of the detail;
         - switch to the Trips tab with the extra `--es rp.tab trips` and take another `screencap`;
         - fail if `logcat` shows `FATAL EXCEPTION`.
      4. Upload `roadprint-debug-apk` and `screenshots`, kept 14 days.
11. **Docs:**
    - `docs/android/PLAN.md` Phase 1: point to this design.
    - ADR 0007 storage row: "0.1: Swift `FileTripStore` (design android-app-0.1); Room revisited later".

## Verification Plan

| Check | Expected |
|---|---|
| `core-tests` (Linux 6.2.4) on PR A | `FileTripStoreTests` pass; the existing suite unchanged |
| `facade-linux` | `AndroidCoreTests` pass on Linux with 6.4.3 |
| `native` | `libRoadPrintCore.so` for both ABIs, all needed libraries found |
| `apk` | the APK builds; the emulator shows the I-80 trip detail (map, 1,037 km or 644 mi, Utah · Nevada · California, I-80) in the screenshots; no `FATAL EXCEPTION` |
| Board, on a phone | install the APK, record a short drive, End: the trip appears with a route. Also run the spike's Phase 0c steps |

## Revision 2: review resolutions (these override the plan above)

The review found the plan sound in shape but fixed these points. Where this list and the sections above differ, this list wins.

### Decision gate
ADR 0007 is still Proposed, and the phone run is pending. The board chose to build 0.1 now (2026-11-30). If the phone run fails and the Kotlin fallback is chosen:
- **Kept:** the Kotlin UI, the service, Gradle, CI and the tokens.
- **Ported:** the facade, `FileTripStore` and `TripDisplay`.

The spike's phone numbers still come from the spike APK. This app is installed on the same phone.

### In the core (PR A, tested on Linux)
- **Display values:**
  - `TripDisplay.row`/`detail` produce Codable `TripRowDisplay`/`TripDetailDisplay`: distance via `DistanceUnit.displayValue`, places, header places, the noun, the main road and `mainRoadName` ("I-80"), the summit in m or ft (`ProfileUnit`), and the `MapScene`;
  - start/end area labels come from `AreaNamer`, with the app's localized format;
  - `Trip.needsProcessing` is shared with iOS;
  - stats fall back to `TripAnalyzer` for unprocessed trips;
  - the façade only encodes these (dates in ms), and the JSON key lists above are replaced by these types.
- **Storage:** `FileTripStore` buffers appends (20 points or 30 s, `flush()`), as iOS `SwiftDataTripStore` does. Kotlin sends each fix; there's no batching timer in Kotlin.

### Facade (`android/core-android`)
- **Product:** `RoadPrintCoreJNI` (`libRoadPrintCoreJNI.so`), so it doesn't clash with the core's product.
- **Linux tests:** the JNI target is `#if os(Android)`, and `shim.h` only includes `<jni.h>` on Android, so `swift test` runs on Linux.
- **Import:** uses `TripImporter.plan`, so the importer and duplicate rules are shared.
- **Session start:** "now" on start and on resume, as iOS `RecordingModel`.
- **Forgotten trips:** at `open`, a trip still recording that ends in a long stop (`TripAnalyzer.unfinishedTripAction == .forgotToEnd`) is ended at that stop without asking. 0.1 has no prompt, and this stops a later drive from being appended to it.
- **New calls:** `defaultUnit(region)`; `detail(..., areaFormat)`; `flush()`.
- **Tests:** facade tests run every call on a plain `Thread` and assert outside it, in a serialized suite.

### App
- **Recording lifecycle:** `RecordingService` owns it. Fixes and End go through one queue, so End can't race the last fix. All core calls run on one `CoreRepo` thread, after `open` (a `CompletableDeferred`). `START_NOT_STICKY`; `MainActivity` restarts the service on reopen when a trip is still recording.
- **Permissions:** fine and coarse are requested together (plus notifications on 33+). Approximate-only and denied each show a message and an "Open Settings" button.
- **Altitude:** `AltitudeConverterCompat` comes from `androidx.core:core-location-altitude` 1.0.1, a new dependency for sea-level altitude, which ADR 0007 requires. It runs on the worker thread. On failure, there is no altitude.
- **Debug:** `buildConfig` is on; extras `rp.importSample` / `rp.tab` work only in debug; the sample asset is present only in CI-built debug APKs.
- **Gradle:**
  - the root is `android/`, with `:app`;
  - `buildscript` has its own repositories;
  - the theme is `android:Theme.Material.NoActionBar` (no MDC dependency);
  - `keepDebugSymbols` as in the spike;
  - `kotlinx-coroutines-android` 1.11.0 is explicit.
- **Tokens:** `gen-tokens.mjs` also writes `Tokens.kt`: both palettes, plus space, radius, size and stroke in dp. `check.sh` and `gen-tokens.test.mjs` check it, and the map strokes come from it.

### CI
- **Shared script:** `collect-native-libs.py` moves to `android/scripts/`, shared with the spike.
- **`android-core-facade.yml`:** Linux only. It also runs on `RoadPrintCore/**` changes.
- **`android-app.yml`:** the `native` and `apk` jobs, with the spike's toolchain steps, plus `android/scripts/smoke-test-app.sh`: install, grant, open the sample trip, take 4 screenshots, fail on `FATAL EXCEPTION`.

### Accepted for 0.1, measured later
- **Rewriting the active trip:** the whole file is re-encoded every 20 points (pretty-printed JSON, about 2 MB at 10,000 points). This gets measured on the phone, and an append-only points file is the fix if it matters.
- **Swift Testing on Android:** discovery inside the app process isn't needed for 0.1.
