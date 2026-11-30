# Android port, Phase 0: shared-core spike

- Date: 2026-11-30. Revision 3, after Elephant-Goldfish review stages 5–9 ([reviews/android-phase0/](reviews/android-phase0/)).
- Status: draft for review.
- Owner: the board (the human owner of RoadPrint), working in a local session. Paperclip agents (the AI company that builds RoadPrint) take no part in Phase 0.
- Implements: [ADR 0007](../adr/0007-android-port.md) "Spike exit criteria", and [PLAN.md](../android/PLAN.md) Phase 0.
- Decision record: the board's instruction of 2026-11-30, given in a local session: "start working on the Android port". It replaces the 2026-11-26 rule "no Android work before the iOS launch". It is recorded here and in the AGENTS.md §7 edit (Phase 0.1). It has no Paperclip issue, because the board asked that Paperclip agents not be involved.
- Review and merge: the board writes, reviews and merges these PRs on GitHub. The Paperclip coordinator isn't used.

## Overview

[ADR 0007](../adr/0007-android-port.md) proposes one core for both apps: `RoadPrintCore`, written in Swift and today built for iOS and Linux, built for Android too with the Swift SDK for Android. Kotlin would draw what the core computes. The ADR makes this depend on a spike with five exit criteria. If the spike fails, the core is ported to Kotlin (ADR 0007 decision 8, "the Kotlin fallback").

This document specifies that spike. It is a measurement, not a product. Its outputs are four new core tests and a short report. The board then chooses between the shared Swift core and the Kotlin fallback.

**How results decide:**
- A CI **fail** on a hard criterion is decisive.
- A CI **pass** is provisional until the same checks run on a real mid-range phone.

The cheapest checks that could rule the shared core out run first.

## Problem Statement

We don't know whether the existing core runs on Android within the ADR 0007 limits: 25 MB of native code per architecture, 500 ms to load the bundled data, and 2 s to render terrain. Five things could stop it:

1. **Bundled data.** The core finds its data files through `Bundle.module`: `places.rpgeo` (country and region outlines, 3.8 MB), `roads.rpgeo` (major roads, 0.8 MB) and `areas.rppl` (place names, 84 KB). `Bundle.module` is not expected to find a resource folder inside an APK. The core also has `PlaceIndex(data:)`, `RoadIndex(data:)` and `AreaNamer(data:)`, which take bytes.
2. **Internationalisation (ICU).** The core uses:
   - `ISO8601DateFormatter` (export, GPX, import);
   - `Calendar` and `TimeZone` (archive file names, share summary);
   - `uppercased(with: Locale(identifier: "de_DE"))` (card text).

   On Android these pull in Foundation's internationalisation layer and the ICU data. Their size per architecture is unknown; the spike measures it. They could also behave differently if ICU data is missing.
3. **Same results everywhere.** Exports, the privacy trim and card art must come out the same on every platform:
   - an exported trip must import unchanged on the other platform;
   - the trim offset must be the same everywhere, so that across many trips the trimmed ends don't reveal where the driver lives;
   - a card must look the same whichever phone drew it.

   Floating-point maths can differ between CPUs (aarch64 fused multiply-add) and between C libraries (Android's bionic vs Linux's glibc).
4. **Toolchain.** The spike pins the Swift 6.4.3 SDK for Android, which needs the matching 6.4.3 host toolchain on Linux or macOS, and Android NDK 30. The repo's core tests pin Swift 6.2.4, and the board's machine is Windows. So the spike builds Android only in CI (Alternatives B and C).
5. **Loading in an app.** A Swift shared library and the libraries it needs must load into an Android app process (`System.loadLibrary`, Android's linker namespaces, the static Swift standard library, libraries stored uncompressed in the APK) and be callable over JNI.

## Goals

1. Run the whole core test suite on an Android emulator, with the same Swift SDK and NDK used for the measured library.
2. Close the core suite's determinism gaps with four new tests and committed goldens. These run on Linux (the existing `core-tests`), on the Android emulator, and on the phone. Whichever way the board decides, they are the shared spec. A Kotlin port must pass them too.
3. Show that the core's native library loads and runs inside an Android app over JNI, using the `init(data:)` initialisers in place of `Bundle.module`.
4. Measure the native size per architecture, with a per-library breakdown that names the ICU library.
5. Measure the time to load the bundled data and to render the Brenner terrain, on the emulator now and on the phone later.
6. Write `docs/android/SPIKE_REPORT.md`, which applies the decision rules below.

## Non-Goals

- **No product code.** The spike app gets its own package name, `com.rimasbac.roadprint.spike`, so it can never claim the real `com.rimasbac.roadprint` on Google Play. `android/spike` and `android/core-bridge` are deleted after the board decides. Phase 1 creates the real bridge (`RoadPrintCoreAndroid`) from scratch.
- **No changes to the core's source code** (`RoadPrintCore/Sources/`). Adding tests and goldens under `RoadPrintCore/Tests/` is allowed. If the core doesn't compile for Android, that's a criterion 1 FAIL with its cause, and the other measurements still run where they can.
- **No changes to `App/` (iOS).**
- **No Jetpack Compose and no AndroidX.** Drawing is the same under both options, so it doesn't help the decision. The app shows the terrain image and the numbers in plain Android views. Compose comes in Phase 1.
- **No storage, recording, purchases, sharing or backup.**
- **No Play Console account and no signing keys.**
- **The JNI-vs-`swift-java` question** (ADR 0007 decision 3) is not settled here. Phase 1 settles it, once the bridge exposes more than four functions.
- **iPhone-vs-Android equality** isn't checked in Phase 0. The new goldens are made on Linux, and today only `projection-golden.json` is also checked on iOS. Both options have to meet this contract, so Phase 1 adds the new goldens to the iOS test target, following `RoadPrintTests/ProjectionGoldenTests.swift`.

## ADR 0007 criteria: what Phase 0 measures

"Discriminates" means the result differs between the shared Swift core and the Kotlin fallback, so it can inform the decision.

| # | ADR 0007 criterion | What Phase 0 measures | Deviation and why | Discriminates | Result rule |
|---|---|---|---|---|---|
| 1 | Core and tests build for aarch64 and x86_64; tests pass on an emulator | Full suite on an x86_64 emulator (API 29). aarch64 test bundle built in CI and run on the phone (step 0c) | aarch64 runs only on the phone: CI has no fast arm64 emulator | yes | FAIL (decisive) if a test fails for a reason other than resource loading (test fixtures, or the core's own bundled data), and the same test passes on Linux with 6.4.3. Resource-only failures: PROVISIONAL, listed by name. A red `core-on-android` job is an expected spike result, not a PR blocker |
| 2 | Same results as Linux for `FoundationXML`, resources, JSON dates, hashing; export goldens byte for byte | The existing goldens plus the new tests, on the emulator and the phone. Independently of test resource loading, the app byte-compares its processed trip with the committed golden (`tripMatchesGolden`). Resources come in through `init(data:)` in the app; `Bundle.module` is only exercised by the tests | `Bundle.module` in an APK isn't a product need: the app passes bytes | yes | Same as row 1. If both test resources and the app check are unavailable: "not measured" |
| 3 | Compose screen with trip summary, heat scene, Brenner terrain, within the iOS budgets | Brenner terrain render time (≤ 2 s). The image is shown in a plain view | Compose, trip summary and heat drawing are dropped: drawing is the same under both options | terrain: yes. Drawing: no | Emulator: PROVISIONAL. Phone: PASS if the slowest of 5 renders ≤ 2 s |
| 4 | Native size ≤ 25 MB per ABI (`bundletool get-size total`); check whether ICU can be avoided | *Native* = the sum of `gzip -9` sizes of the stripped libraries shipped for arm64-v8a. *ICU share* = the `gzip -9` size of the ICU library in a second, dynamically linked arm64 build, used only for this breakdown (the shipped build links ICU inside the bridge). `bundletool get-size total` (MAX, per ABI) is reported alongside, as are the data files' `gzip -9` sizes | Data files are excluded from the limit: a Kotlin port ships them too. The ICU share is an estimate from the dynamic build | yes | PASS if native ≤ 25,000,000 bytes. Over that: "FAIL, known mitigation" if native minus ICU share ≤ 25,000,000; otherwise FAIL (decisive) |
| 5 | Cold core start ≤ 500 ms | First `loadIndexes` call, after the library is loaded (library loading reported separately). `MainRoadTests` prints a second index-load time | One sample per launch. Repeated cold starts wait for the phone | yes | Emulator: PROVISIONAL. Phone: PASS if the slowest of 5 launches ≤ 500 ms |
| (5b) | Loading in an app (Problem 5) | The app loads the library and all four bridge calls return | not in the ADR; added | yes | FAIL (decisive) on a crash or an exception |

## Proposed Architecture

**Phase 0a: core on Android** (decisive fails only):
- `core-linux-643`: the core tests on Linux with Swift 6.4.3. This separates compiler drift from Android problems.
- `core-on-android`: the core tests on an x86_64 emulator, through `skiptools/swift-android-action`.

**Phase 0b: core in an app:**

```
RoadPrintCore (unchanged sources, 4 new tests)
        ▲  path dependency
android/core-bridge (new SwiftPM package, deleted after the decision)
  ├─ SpikeFacade      plain Swift: Data in, Data out
  ├─ CJNI             module map over the NDK's <jni.h>
  └─ RoadPrintBridge  dynamic library: 4 JNI functions calling SpikeFacade
        │  libRoadPrintBridge.so + its libraries, per ABI
        ▼
android/spike (new Gradle project, deleted after the decision)
  └─ SpikeActivity    loads assets → CoreBridge (Kotlin) → timings → one log line + on-screen text and image
```

- **Data flow:** Kotlin reads the three data files from the APK's assets as byte arrays and passes them to Swift. Swift returns UTF-8 JSON, or RGBA bytes for terrain. No objects cross the bridge, so each JNI function only converts byte arrays.
- **Same SDK everywhere:** the `bridge` job builds with the toolchain, SDK and NDK that `skiptools/swift-android-action` installs, by running the action with building and tests turned off. The tests and the measured library therefore come from identical tools.

**Phase 0c: phone** (board, after buying the test phone, PLAN.md Q10):
1. Install the APK artifact and read the numbers on screen.
2. Run the aarch64 core test bundle with `android/spike/scripts/run-core-tests-on-device.sh`.

**Report.** `SPIKE_REPORT.md` is written by hand from the job results, the job summary table, the library list and the phone run.

## Alternatives Considered

### Alternative A: generate the bridge with `swift-java` (`jextract`)
`swift-java` generates Java bindings from Swift declarations. *Rejected for Phase 0:* it adds a dependency and a code generator for four byte-array functions, which need no generated bindings. The Swift project still calls its Java interop work in progress. This leaves ADR 0007 decision 3 open for Phase 1.

### Alternative B: run the spike on the agent server (Linux aarch64)
The Swift SDK for Android should run on a Linux aarch64 host. *Rejected:* the server has 4 GB of RAM, already serialises compilation, and can't run a hardware-accelerated x86_64 emulator. GitHub's Linux runners are free for this public repo and have KVM.

### Alternative C: install WSL and the Android tools on the board's Windows machine
Local builds. *Rejected for Phase 0:* it means installing system software and several GB of downloads, and CI has to run anyway. It may return in Phase 1 for UI work.

### Alternative D: a determinism harness inside the spike
A Linux tool writes golden outputs in the same CI run, and the app compares hashes. *Rejected:* it repeats what the core test suite already does, with a weaker reference (whatever Linux produced in the same run), and it's thrown away whichever option wins. Core tests with committed goldens are kept, and they become the Kotlin port's spec.

### Alternative E: run the spike's numbers through `adb shell` with a command-line tool, without an app
It covers problems 1–4. *Rejected as a replacement:* it doesn't cover problem 5 (loading in an app), and it can't produce an APK for size or the phone. Phase 0a keeps the cheap part of this idea: the core test suite runs on the emulator without an app.

### Alternative F: build the Kotlin port and compare
*Out of scope:* that's ADR 0007 decision 8, built only if the spike fails. The report includes an effort estimate for it.

## Risks & Mitigations

| Risk | Effect | Mitigation |
|---|---|---|
| The Swift 6.4.3 SDK or NDK 30 is missing on the runner, or the action changes | The jobs fail before measuring anything | Actions pinned by commit SHA. NDK 30 installed explicitly with `sdkmanager`. A toolchain failure is reported as "not measured", not as a criterion FAIL |
| Test fixtures don't load on the emulator (`Bundle.module`) | Many core tests fail for the wrong reason, hiding real ones | The rule in row 1: fixture-only failures are PROVISIONAL and listed by name. Phase 1 fixes fixture loading |
| Emulator or KVM flakiness and timeouts | A red job with no result | Boot timeout of 600 s. A rerun from `workflow_dispatch`. The report records reruns |
| Noisy timings on shared runners | Misleading numbers near a limit | Emulator timings are never decisive. The phone decides |
| Supply chain: third-party actions and downloaded toolchains run in CI | Compromised build tools | Actions pinned by SHA. `permissions: contents: read`. No secrets in the workflow. The Swift SDK comes from download.swift.org and the NDK from Google's `sdkmanager` |
| The debug APK is downloadable from a public repo | Someone installs it | Separate package name and label "RoadPrint spike". No network permission. Artifact kept 7 days |

## Non-Functional Requirements

| Requirement | Limit (source) |
|---|---|
| Native size, arm64-v8a, download | ≤ 25 MB (ADR 0007 criterion 4) |
| Cold index load | ≤ 500 ms on the phone (ADR 0007 criterion 5) |
| Brenner terrain render | ≤ 2 s on the phone, the slowest of 5 standing in for p95 (ADR 0007 criterion 3, ADR 0006) |
| No network | The spike app declares no `INTERNET` permission (AGENTS.md §8) |
| Existing CI | No edits to existing workflows. Every PR still passes the `static-checks` job of `core-tests` |

## Future Improvements

- **Phase 1:**
  - the real `android/app` (Compose) and `RoadPrintCoreAndroid`;
  - the decision between JNI and `swift-java`;
  - fixture loading on Android;
  - the new goldens in the iOS test target;
  - a decision on moving `core-tests` from Swift 6.2.4 to 6.4.3.
- **If ICU is the reason the size fails:** move the core to `Date.ISO8601FormatStyle`, an explicit uppercase mapping and fixed-UTC date maths, so it links only `FoundationEssentials` and `FoundationXML`. First audit the calls listed in Problem 2. Then measure, before the change is made.

## Detailed Implementation Plan

Paths are relative to the repo root. Nothing outside these lists is created or changed. Three PRs land in order, then one report commit (item 31). Each PR leaves the repo building, and each passes the `static-checks` job that `core-tests` runs on every PR.

### Pinned versions

Before use, confirm that each action tag still resolves to the listed SHA, and that each version exists. If a pinned version doesn't exist, stop and record "not measured: toolchain". Don't substitute another version.

| Item | Value |
|---|---|
| Swift toolchain and SDK for Android | 6.4.3, through `skiptools/swift-android-action` (`swift-version: 6.4.3`), which installs `swift-6.4.3-RELEASE_android` from download.swift.org |
| Swift for Linux jobs | container `swift:6.4.3-noble` (spike), `swift:6.2.4-noble` (goldens, as `core-tests`) |
| Android NDK | **floating within 30**: the newest `ndk;30.*` that `sdkmanager --list` offers on the run day. The exact revision is printed in every job and recorded in the report |
| Android API levels | compile triple `android29`; emulator API 29 (core tests) and API 34 (app); `minSdk 29`; `compileSdk` and `targetSdk 36` |
| Android Gradle Plugin / Gradle / JDK | 9.4.0 / 9.6.0 / Temurin 17 |
| bundletool | 1.18.3, `https://github.com/google/bundletool/releases/download/1.18.3/bundletool-all-1.18.3.jar` |
| `skiptools/swift-android-action` | v2.9.5 `2044b79660f201ccef8cbce62877e4ec5409f9c8`. Inputs used: `swift-version`, `ndk-version`, `package-path`, `android-api-level`, `free-disk-space`, `build-package`, `build-tests`, `run-tests`. Outputs used: `swift-install` (host toolchain root), `swift-sdk` (installed SDK ID) |
| `reactivecircus/android-emulator-runner` | v2.38.0 `c9c93e6ba9c4194322e114c40970d5983d9a07cc` |
| `gradle/actions/setup-gradle` | v6.4.1 `7296c772c13d12d9871528814b51fb2143c138ef` |
| `actions/setup-java` | v6.3.0 `d1374f8ac74474200d16ef8ecee22c7ae7a51880` |
| `actions/checkout` | v7.0.1 `3d3c42e5aac5ba805825da76410c181273ba90b1` |
| `actions/upload-artifact` / `download-artifact` | v7.0.2 `cf430e030ddbb5b0abf93d22962f4752f3646cd9` / v8.0.2 `9000827ccba6bdab643e8b6fd33ac0654aef8333` |

New third-party dependencies (AGENTS.md §8), CI only. Both are removed with the spike, unless Phase 1 adopts them:
- `skiptools/swift-android-action`: installs the Swift SDK for Android, boots an emulator, and pushes and runs SwiftPM tests on it.
- `reactivecircus/android-emulator-runner`: boots an emulator for a script. `skiptools/swift-android-action` uses it internally.

### PR 1: docs (Phase 0.1)

1. `docs/designs/android-phase0-spike.md` and `docs/designs/reviews/android-phase0/*.md` (Create): this document and the review reports.
2. `AGENTS.md` (Modify). In §7, replace the paragraph that starts `**No Android work before the iOS App Store launch**` with:
   `**Android Phase 0 has started** (board, 2026-11-30): the shared-core spike in [docs/designs/android-phase0-spike.md](docs/designs/android-phase0-spike.md). The board runs it directly. Paperclip agents don't take Android work until the board opens Android issues.`
3. `docs/android/PLAN.md` (Modify).
   - In §1, replace the paragraph that starts `**Board decision, 2026-11-26: no Android work before the iOS App Store launch.**` with:
     `**Board decision, 2026-11-30: Android Phase 0 starts now**, run by the board in a local session ([design](../designs/android-phase0-spike.md)). The Play Console account still waits until the iOS launch.`
   - In the §1 table (columns Band / Starts / Why), replace the rows whose Band is "Now, until the iOS launch" and "Right after the iOS App Store launch" with:
     - `| Now | Phase 0 spike (board) | Tests whether RoadPrintCore builds, passes its tests and fits the size and speed limits on Android |`
     - `| After the iOS App Store launch | Play Console account | Account verification lead times, see PLAY_STORE.md §1 |`
   - In §2 Phase 0, replace `(1–2 weeks, one engineer + CTO)` with `(board, local session; design in docs/designs/android-phase0-spike.md)`.
   - In §5, set Q2's answer to `**Decided (board, 2026-11-30): Phase 0 now, Play Console after the iOS launch.**`
4. `docs/adr/0007-android-port.md` (Modify). Replace the status line with:
   `- Status: **Proposed.** Board, 2026-11-30: Phase 0 spike started ([design](../designs/android-phase0-spike.md)). Decision 3 (JNI vs swift-java) moves to Phase 1.`

### PR 2: core goldens (Phase 0a, tests only)

5. `RoadPrintCore/Tests/RoadPrintCoreTests/GoldenFiles.swift` (Create). Imports `Foundation` and `Testing`. `enum GoldenFiles`:
   - **Candidate writing.** `static let outputDirectory = ProcessInfo.processInfo.environment["GOLDEN_OUTPUT_DIR"]`. When it is set, each compare function first writes its candidate to `<dir>/<name>`, creating the folder if needed. This follows the existing `MAP_SCENE_OUTPUT_DIR` pattern in `MapSceneTests`.
   - **`static func load(_ name: String) throws -> Data`.** Uses `Bundle.module.url(forResource: name, withExtension: nil, subdirectory: "Fixtures")`. If that is nil, it throws `Fixtures.Missing(name: name)`.
   - **`static func compareBytes(_ actual: Data, name: String, sourceLocation: SourceLocation = #_sourceLocation) throws`:**
     1. Write the candidate (see above).
     2. Load the golden (`expected`).
     3. If `actual != expected`, find the first index `i` where they differ. Then call `Issue.record("\(name): first difference at byte \(i): \(String(describing: actual[safe: i])) vs \(String(describing: expected[safe: i])); lengths \(actual.count) vs \(expected.count)", sourceLocation: sourceLocation)`. Define a private `subscript(safe:)` on `Data` that returns nil past the end.
   - **`struct Thumbnail: Codable, Equatable { var width, height, cols, rows: Int; var rgb: [Int] }`**, with `static func make(rgba: [UInt8], width: Int, height: Int, cols: Int = 32) -> Thumbnail`:
     - `rows = max(1, Int((Double(cols) * Double(height) / Double(width)).rounded()))`.
     - Cell `(c, r)` covers `x` in `c*width/cols ..< (c+1)*width/cols` and `y` in `r*height/rows ..< (r+1)*height/rows`, using integer division.
     - For each cell, in row-major order (`r` outer, `c` inner), append three values: `floor(sum / pixelCount)` of R, of G and of B over the cell's pixels. The input stride is 4 bytes (RGBA), and alpha is ignored.
     - `rgb.count == rows * cols * 3`.
   - **`static func compareThumbnail(_ thumb: Thumbnail, name: String, tolerance: Int = 2, sourceLocation: SourceLocation = #_sourceLocation) throws`:**
     1. Write the candidate as `JSONEncoder` output with `.sortedKeys`.
     2. Decode the golden.
     3. `#expect` equal `width`, `height`, `cols` and `rows`.
     4. Count the entries where `abs(a - b) > tolerance`. If the count is above 0, call `Issue.record("\(name): \(count) values out of tolerance, first at index \(first)", sourceLocation: sourceLocation)`.
6. `RoadPrintCore/Tests/RoadPrintCoreTests/GoldenFilesTests.swift` (Create): `@Test func thumbnailAveragesCellsPerChannel()`.
   - Input: a 4×2 RGBA image where the left 2×2 block has R = 10, 20, 30, 40, and the right block is all (100, 0, 0).
   - With `cols: 2`, the result is `rows == 1` and `rgb == [25, 0, 0, 100, 0, 0]`.
7. `RoadPrintCore/Tests/RoadPrintCoreTests/ProcessedTripGoldenTests.swift` (Create). `@Test func processedI80ExportMatchesGolden() throws`:
   ```swift
   let points = try Fixtures.points("i80-slc-sac")
   let trip = Trip(id: UUID(uuidString: "6F9619FF-8B86-D011-B42D-00C04FC964FF")!, createdAt: points[0].timestamp,
                   status: .recording, points: points, endedAt: points[points.count - 1].timestamp)
   var processed = TripProcessor(placeIndex: try PlaceIndex.bundled(), roadIndex: try RoadIndex.bundled()).process(trip)
   processed.updatedAt = processed.createdAt   // already equal today; keeps the golden stable if processing ever bumps updatedAt
   try GoldenFiles.compareBytes(ExportJSON.encoder().encode(processed), name: "processed-trip-i80-golden.json")
   ```
8. `RoadPrintCore/Tests/RoadPrintCoreTests/TerrainCardTests.swift` (Modify: append only, existing code unchanged). The file-level `private` helpers `line`, `Bump`, `SyntheticRelief` and `landCover` are visible to code in the same file.
   - `private let brennerRoute = line([(47.21, 11.40), (47.10, 11.45), (47.00, 11.51), (46.90, 11.45), (46.80, 11.57), (46.71, 11.65), (46.60, 11.55), (46.55, 11.40)])`: the same points as `planBrennerChoosesZoom10`, at the default altitude of 1,000 m.
   - `private let brennerRelief = SyntheticRelief(bumps: [...])` with three bumps:
     - `Bump(amp: 600, lat: 0, latSigma: 0, lon: 0, lonSigma: 0)`: a flat 600 m base.
     - `Bump(amp: 2400, lat: 47.0, latSigma: 0.08, lon: 11.5, lonSigma: 0.5)`: a 2,400 m east–west ridge at 47.0° N.
     - `Bump(amp: 1500, lat: 46.75, latSigma: 0.06, lon: 11.75, lonSigma: 0.06)`: a 1,500 m peak beside the road.
   - `@Test func brennerRasterMatchesGolden() throws`:
     ```swift
     let req = TerrainRequest(mode: .route, route: brennerRoute, places: [])
     let plan = try #require(TerrainCard.plan(req))
     let render = TerrainCard.render(req, plan: plan, tiles: brennerRelief.tiles(for: plan), landCover: landCover)
     try GoldenFiles.compareThumbnail(.make(rgba: render.rgba, width: render.width, height: render.height),
                                      name: "terrain-brenner-thumb-golden.json")
     ```
9. `RoadPrintCore/Tests/RoadPrintCoreTests/LocaleBehaviourTests.swift` (Create):
   - `@Test func cardUppercaseExpandsSharpS() { #expect(CardText.uppercased("Straße über") == "STRASSE ÜBER") }`. This pins the card text mapping.
   - `@Test func icuLocaleTailoringIsPresent() { #expect("istanbul".uppercased(with: Locale(identifier: "tr_TR")) == "İSTANBUL") }`. It fails if Foundation runs without ICU locale data. That is what Problem 2 asks about on Android.
10. `.github/workflows/core-goldens.yml` (Create). Triggers: `workflow_dispatch`, and `pull_request` limited to `GoldenFiles.swift` and the workflow file (GitHub can dispatch a workflow only once it is on `main`, so PR 2 needs the PR trigger). `permissions: contents: read`. One job: `ubuntu-latest`, `timeout-minutes: 20`, container `swift:6.2.4-noble`, the same image and debug configuration as `core-tests`. Steps:
    1. `actions/checkout` (pinned SHA).
    2. With `GOLDEN_OUTPUT_DIR=${{ github.workspace }}/build/goldens`, run `swift test --package-path RoadPrintCore --filter "processedI80ExportMatchesGolden|brennerRasterMatchesGolden" || true`. It fails until the goldens exist; the candidates are written first.
    3. Upload `build/goldens/` as artifact `golden-candidates`, with `retention-days: 7`.

    The reference is therefore x86_64 Linux, Swift 6.2.4, debug.
11. `RoadPrintCore/Tests/RoadPrintCoreTests/Fixtures/processed-trip-i80-golden.json` and `terrain-brenner-thumb-golden.json` (Create). The procedure:
    1. Push PR 2 without them.
    2. Run `core-goldens` on the PR branch.
    3. The board downloads `golden-candidates` and checks them: the trip JSON has `route` and `places`, and the thumbnail is 32 × 57 cells.
    4. Commit both files.
    5. `core-tests` and `ios-build` on that commit must pass.
    6. One-time check: change one value in each golden, confirm that the test fails, then revert.

    CI never updates goldens. It only produces candidates. AGENTS.md §2's local `check.sh` can't run on the board's Windows machine, so `core-tests` stands in for it on this PR.

### PR 3: spike (Phase 0a CI, Phase 0b)

12. `android/core-bridge/Package.swift` (Create): swift-tools-version 6.0, name `RoadPrintCoreBridge`.
    - `platforms: [.macOS(.v15)]`, which matches RoadPrintCore's minimum so SwiftPM resolves the dependency on a Mac.
    - Product: `.library(name: "RoadPrintBridge", type: .dynamic, targets: ["RoadPrintBridge"])`.
    - Dependency: `.package(path: "../../RoadPrintCore")`.
    - Targets:
      - `SpikeFacade`, depending on `.product(name: "RoadPrintCore", package: "RoadPrintCore")`;
      - `.systemLibrary(name: "CJNI", path: "Sources/CJNI")`;
      - `RoadPrintBridge`, depending on `SpikeFacade` and `CJNI`.
    - `swiftLanguageModes: [.v6]`.
13. `android/core-bridge/Sources/CJNI/module.modulemap` (`module CJNI [system] { header "shim.h" export * }`) and `shim.h` (`#include <jni.h>`) (Create).
14. `android/core-bridge/Sources/SpikeFacade/SpikeFacade.swift` (Create). It imports Foundation and RoadPrintCore, and declares `public enum SpikeFacade`, containing:
    - **Types:**
      - `public enum SpikeError: Error, CustomStringConvertible { case emptyGPX, noTerrainPlan }`, whose descriptions are "GPX has no points" and "terrain plan is nil".
      - `public struct Indexes: Sendable { public let places: PlaceIndex; public let roads: RoadIndex; public let areas: AreaNamer }`. `areas` is only timed while loading: `TripProcessor` doesn't use it.
      - `public struct BrennerJob: Sendable { public let request: TerrainRequest; public let plan: TerrainPlan; public let tiles: [TerrainTileID: TerrainTile]; public let landCover: TerrainLandCover }`.
    - **`public static let tripID = UUID(uuidString: "6F9619FF-8B86-D011-B42D-00C04FC964FF")!`**
    - **`public static func loadIndexes(places: Data, roads: Data, areas: Data) throws -> Indexes`**: calls the three `init(data:)` initialisers.
    - **`public static func processGPX(_ gpx: Data, indexes: Indexes) throws -> Data`**:
      1. `points = try GPXReader.parse(gpx)`; if `points` is empty, throw `.emptyGPX`.
      2. Build the `Trip` exactly as item 7 does, with `tripID`.
      3. `TripProcessor(placeIndex: indexes.places, roadIndex: indexes.roads).process`.
      4. Set `updatedAt = createdAt`.
      5. Return `try ExportJSON.encoder().encode(processed)`.
    - **`public static func prepareBrenner() throws -> BrennerJob`.** It builds the request and plan from copies of item 8's `brennerRoute` and `brennerRelief`, with a comment that they must stay equal to `TerrainCardTests`. Tiles come from a copy of `SyntheticRelief.tile(_:)` (`TerrainCardTests.swift`, lines 18–44). The land cover is 360×180 of RGB (96, 124, 70). It throws `.noTerrainPlan` if the plan is nil.
    - **`public static func render(_ job: BrennerJob) -> TerrainRender`**: `TerrainCard.render(job.request, plan: job.plan, tiles: job.tiles, landCover: job.landCover)`.
15. `android/core-bridge/Sources/RoadPrintBridge/JNIExports.swift` (Create). It imports `CJNI`, `SpikeFacade` and `Foundation`.
    - **State:** `final class BridgeState: @unchecked Sendable { let lock = NSLock(); var indexes: SpikeFacade.Indexes?; var brenner: SpikeFacade.BrennerJob? }`, with one global `let state = BridgeState()`.
    - **Helpers:**
      - `func data(_ env: UnsafeMutablePointer<JNIEnv?>, _ a: jbyteArray) -> Data`: `GetArrayLength`, then `GetByteArrayRegion`.
      - `func array(_ env: UnsafeMutablePointer<JNIEnv?>, _ d: Data) -> jbyteArray?`: `NewByteArray`, then `SetByteArrayRegion`.
      - `func fail(_ env: UnsafeMutablePointer<JNIEnv?>, _ message: String)`: `FindClass("java/lang/RuntimeException")`, then `ThrowNew`.
    - **Exports.** Each is a `public` function with `@_cdecl("Java_com_rimasbac_roadprint_spike_CoreBridge_<name>")` and parameters `(_ env: UnsafeMutablePointer<JNIEnv?>, _ thiz: jobject, …)`. On a Swift error it calls `fail` and returns `nil`, `()` or nothing:
      - `loadIndexes(places: jbyteArray, roads: jbyteArray, areas: jbyteArray)`
      - `processGpx(gpx: jbyteArray) -> jbyteArray?`. Without indexes, it fails with "indexes not loaded".
      - `prepareBrenner()`
      - `renderBrenner() -> jbyteArray?`. It returns 8 bytes (width and height as big-endian Int32), then the RGBA bytes. Without a prepared job, it fails with "brenner not prepared".
16. `android/spike/settings.gradle.kts` (Create):
    - `pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }`
    - `dependencyResolutionManagement { repositories { google(); mavenCentral() } }`
    - `rootProject.name = "roadprint-spike"`
    - `include(":app")`
17. `android/spike/build.gradle.kts` (Create): `plugins { id("com.android.application") version "9.4.0" apply false }`.
18. `android/spike/gradle.properties` (Create): `org.gradle.jvmargs=-Xmx3g`.
19. `android/spike/app/build.gradle.kts` (Create). `plugins { id("com.android.application") }`, no dependencies, and:
    ```kotlin
    android {
        namespace = "com.rimasbac.roadprint.spike"; compileSdk = 36
        defaultConfig { applicationId = "com.rimasbac.roadprint.spike"; minSdk = 29; targetSdk = 36
            versionCode = 1; versionName = "0.0.1-spike"; ndk { abiFilters += listOf("arm64-v8a", "x86_64") } }
        packaging { jniLibs { useLegacyPackaging = false; keepDebugSymbols += "**/*.so" } }
    }
    ```
    The libraries are already stripped by item 23, and `keepDebugSymbols` stops AGP from changing them again. Kotlin compiles through AGP 9's built-in Kotlin.
20. `android/spike/app/src/main/AndroidManifest.xml` (Create). `<application android:label="RoadPrint spike">` contains one `<activity android:name=".SpikeActivity" android:exported="true">` with a MAIN/LAUNCHER intent filter. No `<uses-permission>`.
21. `android/spike/app/src/main/kotlin/com/rimasbac/roadprint/spike/CoreBridge.kt` (Create):
    ```kotlin
    object CoreBridge {
        init { System.loadLibrary("RoadPrintBridge") }
        fun warmUp() {}
        external fun loadIndexes(places: ByteArray, roads: ByteArray, areas: ByteArray)
        external fun processGpx(gpx: ByteArray): ByteArray
        external fun prepareBrenner()
        external fun renderBrenner(): ByteArray
    }
    ```
    The first access to `CoreBridge` runs `System.loadLibrary`. That is what `loadLibraryMs` measures.
22. `android/spike/app/src/main/kotlin/com/rimasbac/roadprint/spike/SpikeActivity.kt` (Create). `class SpikeActivity : android.app.Activity`. `onCreate` shows "Running…" in a `TextView`, then starts one background `Thread` that does the following, in order:
    1. Read the assets `places.rpgeo`, `roads.rpgeo`, `areas.rppl`, `i80-slc-sac.gpx` and `processed-trip-i80-golden.json`.
    2. Time `CoreBridge.warmUp()` as `loadLibraryMs`.
    3. Time `loadIndexes` as `indexLoadMs`.
    4. Run `processGpx` 5 times, giving `processMedianMs` and `processMaxMs`. Set `tripMatchesGolden` = the last result `contentEquals` the golden asset, and `tripJsonBytes` = its length.
    5. Call `prepareBrenner` once, untimed.
    6. Run `renderBrenner` 5 times, giving `terrainMedianMs` and `terrainMaxMs`.
    7. Build an `org.json.JSONObject` with those values, plus `abi` (`Build.SUPPORTED_ABIS[0]`), `sdkInt` (`Build.VERSION.SDK_INT`), `device` (`Build.MODEL`) and `ok: true`. On any exception: `ok: false` and `error: message`.
    8. Log exactly one line: `Log.i("RPSPIKE", "RPSPIKE " + json)`.
    9. On the UI thread, show a `ScrollView` holding a `LinearLayout` with:
       - a `TextView` with `json.toString(2)` and `setTextIsSelectable(true)`, so the board can copy it on the phone;
       - an `ImageView` with the last render (`Bitmap.createBitmap(w, h, ARGB_8888)`, then `copyPixelsFromBuffer` over the RGBA bytes after the 8-byte header).
23. `android/spike/scripts/collect-native-libs.py` (Create). Arguments: `<ndk-bin> <abi> <entry.so-or-exe> <out-dir> <libs-txt> <search-dir>...`, where `<ndk-bin>` is the NDK's `toolchains/llvm/prebuilt/linux-x86_64/bin`.
    - Copy the entry into `out-dir`. Walk the `NEEDED` entries reported by `<ndk-bin>/llvm-readelf -d`.
    - Skip Android system libraries: `libc.so`, `libm.so`, `libdl.so`, `liblog.so`, `libandroid.so`, `libz.so`.
    - For every other library, take the first match in the search directories, check its ELF machine (`llvm-readelf -h`) against `<abi>`, copy it and walk it. Exit 1 if a library isn't found or the machine doesn't match.
    - Run `<ndk-bin>/llvm-strip --strip-unneeded` on every copied file. Skip the entry if it's an executable.
    - Write `<libs-txt>`, one tab-separated line per library: `name`, `raw_bytes`, `gzip9_bytes` (Python `gzip.compress(data, 9)`), and a 4th column `ICU` when the name contains `icu` (case-insensitive).
24. `android/spike/scripts/run-on-emulator.sh` (Create). Argument: `<apk>`.
    - Run `adb install -r`, `adb logcat -c`, then `adb shell am start -W -n com.rimasbac.roadprint.spike/.SpikeActivity`.
    - Poll `adb logcat -d -s RPSPIKE` every 2 s, for up to 180 s, until a line contains `RPSPIKE {`.
    - Write the JSON after the prefix to `metrics.json`. On timeout, save `logcat.txt` and exit 1.
25. `android/spike/scripts/summarize.py` (Create). Arguments: `<metrics.json> <size.csv> <libs-arm64-v8a.txt> <libs-measure-arm64.txt> <assets-dir>`.
    - **Exit code.** Exit 1 only if `ok` is false. Criterion results are reported, not enforced, because emulator timings are provisional and the board decides.
    - **Formulas:**
      - `native = sum(gzip9_bytes)` of `libs-arm64-v8a.txt`.
      - `icu = sum(gzip9_bytes)` of the lines marked `ICU` in `libs-measure-arm64.txt`, or "not found" if there are none.
      - The data files are the `gzip -9` sizes of the three `.rpgeo`/`.rppl` assets.
      - `bundletool` is the `MAX` column of the `arm64-v8a` row in `size.csv`.
    - **Output.** Write `spike-summary.md`, with one row per criterion (4, 5, 5b, 3, 2-app) under the rules in "ADR 0007 criteria", using 25,000,000 bytes as the limit. Append it to `$GITHUB_STEP_SUMMARY`.
26. `android/spike/scripts/test_summarize.py` (Create). Uses `unittest` and builds fixture inputs in a temp folder. Three cases: native 20 MB (PASS); native 30 MB with ICU 8 MB ("FAIL, known mitigation"); native 30 MB with ICU 2 MB (FAIL). Plus `ok: false`, which exits 1.
27. `android/spike/scripts/run-core-tests-on-device.sh` (Create, for Phase 0c). Argument: the unzipped `core-tests-arm64` folder. It runs in Git Bash on the board's machine, with `adb` on `PATH`. It:
    1. starts with `export MSYS_NO_PATHCONV=1` and `set -e`;
    2. runs `adb shell mkdir -p /data/local/tmp/rp-core`;
    3. runs `adb push <folder>/. /data/local/tmp/rp-core/`;
    4. runs `adb shell chmod 755 /data/local/tmp/rp-core/RoadPrintCorePackageTests.xctest`;
    5. runs the binary twice, through `adb shell "cd /data/local/tmp/rp-core && LD_LIBRARY_PATH=. ./RoadPrintCorePackageTests.xctest"`, and the same again with `--testing-library swift-testing` appended. The first run covers XCTest, the second Swift Testing;
    6. prints both outputs and exits non-zero if either run does.
28. `android/spike/.gitignore` (Create): `.gradle/`, `build/`, `app/src/main/jniLibs/`, `app/src/main/assets/`, `local.properties`.
29. `.github/workflows/android-spike.yml` (Create).
    - **Triggers:** `workflow_dispatch`, and `pull_request` with paths `android/spike/**`, `android/core-bridge/**` and `.github/workflows/android-spike.yml`. Core changes deliberately don't trigger it: emulators on every core PR would break AGENTS.md §4's no-duplicate-checks rule. Re-run by hand after core changes.
    - **Workflow settings:** `permissions: contents: read`, and `concurrency: { group: "android-spike-${{ github.ref }}", cancel-in-progress: true }`.
    - **Steps used in several jobs:**
      - *Enable KVM*:
        ```
        echo 'KERNEL=="kvm", GROUP="kvm", MODE="0666", OPTIONS+="static_node=kvm"' | sudo tee /etc/udev/rules.d/99-kvm4all.rules
        sudo udevadm control --reload-rules
        sudo udevadm trigger --name-match=kvm
        ```
      - *Install NDK 30* (default `shell`):
        ```
        SDKM=$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager
        NDK=$($SDKM --list | grep -o 'ndk;30\.[0-9.]*' | sort -V | tail -1)
        $SDKM --install "$NDK" < <(yes)
        echo "ANDROID_NDK_HOME=$ANDROID_HOME/ndk/${NDK#ndk;}" >> "$GITHUB_ENV"
        echo "ANDROID_NDK_ROOT=$ANDROID_HOME/ndk/${NDK#ndk;}" >> "$GITHUB_ENV"
        grep Pkg.Revision "$ANDROID_HOME/ndk/${NDK#ndk;}/source.properties"
        ```
    - **Job `core-linux-643`** (`ubuntu-24.04`, `timeout-minutes: 30`, container `swift:6.4.3-noble`):
      1. Checkout.
      2. `swift test --package-path RoadPrintCore`.
    - **Job `core-on-android`** (`ubuntu-24.04`, `timeout-minutes: 60`):
      1. Checkout.
      2. Enable KVM.
      3. Install NDK 30.
      4. `skiptools/swift-android-action` with `swift-version: 6.4.3`, `ndk-version: "30"`, `package-path: RoadPrintCore`, `android-api-level: 29` and `free-disk-space: true`.

      No `continue-on-error`. A red result is a spike result (criteria row 1).
    - **Job `bridge`** (`ubuntu-24.04`, `timeout-minutes: 45`):
      1. Checkout, then Install NDK 30.
      2. Run `skiptools/swift-android-action` (step `id: sdk`) with the same `swift-version`, `ndk-version`, `android-api-level`, `package-path: RoadPrintCore`, and `build-package: false`, `build-tests: false`, `run-tests: false`.
      3. Find the tools:
         - `SWIFT=$(find "${{ steps.sdk.outputs.swift-install }}" -path '*/bin/swift' -type f | head -1)` and `SDK="${{ steps.sdk.outputs.swift-sdk }}"`.
         - If either is empty, use `SWIFT=$(command -v swift)` and `SDK=$($SWIFT sdk list | grep -i android | head -1)`.
         - Print both, plus `find "$ANDROID_NDK_HOME" -name jni.h | head -1`.
         - If any of the three is still empty, fail with `::error::not measured: toolchain`.
      4. For each pair (`aarch64-unknown-linux-android29`, `arm64-v8a`, `aarch64`) and (`x86_64-unknown-linux-android29`, `x86_64`, `x86_64`):
         - Build: `$SWIFT build -c release --package-path android/core-bridge --swift-sdk "$SDK" --triple <triple> --static-swift-stdlib --product RoadPrintBridge`. This is the form in swift.org's Android getting-started guide.
         - Set `BIN=$($SWIFT build -c release --package-path android/core-bridge --swift-sdk "$SDK" --triple <triple> --show-bin-path)`.
         - Set `SEARCH="$BIN $(find ~/.swiftpm ~/.config/swiftpm -path '*swift-sdks*' -path '*<arch>*' -name '*.so' -printf '%h\n' 2>/dev/null | sort -u) $ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/lib/<arch>-linux-android"`.
         - Run `collect-native-libs.py "$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin" <abi> "$BIN/libRoadPrintBridge.so" out/jniLibs/<abi> out/libs-<abi>.txt $SEARCH`.
      5. *ICU breakdown, arm64 only:* repeat the arm64 build without `--static-swift-stdlib` into `--scratch-path .build-dyn`, then run `collect-native-libs.py … out/measure/arm64-v8a out/libs-measure-arm64.txt …` with that build's bin path first in `SEARCH`. This build is never packaged.
      6. *aarch64 core tests:*
         - Run `$SWIFT build --build-tests --package-path RoadPrintCore --swift-sdk "$SDK" --triple aarch64-unknown-linux-android29 --static-swift-stdlib`. If that fails, run it again without `--static-swift-stdlib`, and say so in the step log.
         - Set `TBIN` from the same command with `--show-bin-path`.
         - Run `collect-native-libs.py … arm64-v8a "$TBIN/RoadPrintCorePackageTests.xctest" out/core-tests-arm64 out/libs-tests-arm64.txt $TBIN <search dirs as in step 4>`.
         - Copy `$TBIN/*.resources` into `out/core-tests-arm64/`.
      7. Upload `native` (`out/jniLibs`, `out/libs-*.txt`) and `core-tests-arm64` (`out/core-tests-arm64`), with `retention-days: 7`.
    - **Job `app`** (`ubuntu-24.04`, `needs: bridge`, `timeout-minutes: 45`):
      1. Checkout. Download `native` to `out/`.
      2. Copy `out/jniLibs/*` to `android/spike/app/src/main/jniLibs/`.
      3. Copy the three files in `RoadPrintCore/Sources/RoadPrintCore/Resources/`, plus `Fixtures/i80-slc-sac.gpx` and `Fixtures/processed-trip-i80-golden.json` from `RoadPrintCore/Tests/RoadPrintCoreTests/`, to `android/spike/app/src/main/assets/`.
      4. Set up Java 17 (Temurin) and Gradle 9.6.0, then run `gradle -p android/spike :app:assembleDebug :app:bundleDebug`.
      5. Download bundletool 1.18.3. Run `java -jar bundletool.jar build-apks --bundle android/spike/app/build/outputs/bundle/debug/app-debug.aab --output app.apks`, then `java -jar bundletool.jar get-size total --apks app.apks --dimensions=ABI > size.csv`.
      6. `python3 -m unittest android/spike/scripts/test_summarize.py`.
      7. Enable KVM. Run `reactivecircus/android-emulator-runner` with `api-level: 34`, `arch: x86_64`, `target: google_apis`, `emulator-boot-timeout: 600` and `script: bash android/spike/scripts/run-on-emulator.sh android/spike/app/build/outputs/apk/debug/app-debug.apk`.
      8. `python3 android/spike/scripts/summarize.py metrics.json size.csv out/libs-arm64-v8a.txt out/libs-measure-arm64.txt android/spike/app/src/main/assets`.
      9. With `if: always()` and `retention-days: 7`, upload `spike-apk` (the debug APK) and `spike-metrics` (`metrics.json`, `size.csv`, `out/libs-*.txt`, `spike-summary.md`, and `logcat.txt` if present).

### Report commit (after PR 3's first complete run)

30. The board installs the APK and runs item 27 on the test phone when it has one (Phase 0c).
31. `docs/android/SPIKE_REPORT.md` (Create, in a docs-only commit by the board). It contains:
    - **CI results:** the run links; the result per criterion; the per-library sizes and the ICU share; core test failures by name and cause; and the jobs re-run, with why (flake or fix).
    - **Phone run (Phase 0c):** this heading is always present. Its body reads "Pending" until the phone run.
    - **Cost signals:** CI minutes per run; the toolchain workarounds needed; and an effort estimate for the Kotlin fallback, based on `wc -l` over `RoadPrintCore/Sources` and `RoadPrintCore/Tests` at the report's commit.

## Verification Plan

| Check | Expected |
|---|---|
| Every PR | `core-tests` › `static-checks` passes |
| PR 2 | `core-tests` (debug, 6.2.4) and `ios-build` run and pass with the committed goldens, and all existing tests still pass. Record the `core-tests` duration against its 12-minute timeout. A one-time edit to a golden makes the test fail. After merge, `core-evidence` runs on `main` and passes |
| `core-linux-643` | The full suite passes with 6.4.3. Failures only under 6.4.3 are listed in SPIKE_REPORT.md as compiler drift |
| `core-on-android` | The full suite passes, or the failures are listed by cause under rule 1 of "ADR 0007 criteria". A red job doesn't block PR 3 |
| `bridge` | Both ABIs built and stripped. Every needed library found with the right ELF machine. `libs-*.txt` and `libs-measure-arm64.txt` written. NDK revision printed |
| `app` | An APK and AAB with both ABIs. `test_summarize.py` passes. One `RPSPIKE {…"ok":true…}` line within 180 s. `spike-summary.md` in the job summary |
| Phone (0c) | The app shows the metrics JSON and the terrain image. `run-core-tests-on-device.sh` exits 0, with a non-zero test count in both runs |
