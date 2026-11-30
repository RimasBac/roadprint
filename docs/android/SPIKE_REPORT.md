# Android Phase 0 spike: report

- Date: 2026-11-30.
- Design: [docs/designs/android-phase0-spike.md](../designs/android-phase0-spike.md).
- Decision it informs: [ADR 0007](../adr/0007-android-port.md), shared Swift core vs Kotlin fallback.
- Code: `android/core-bridge`, `android/spike`, `.github/workflows/android-spike.yml` (PR #133); core goldens (PR #132).

## Summary

**Every CI-measurable criterion passes.** The shared Swift core:
- compiles for Android;
- passes its whole test suite on an Android emulator, including the new cross-platform goldens;
- loads and runs inside an Android app over JNI;
- produces a processed trip byte-identical to the Linux golden;
- fits the native size limit, with 2.8 MB to spare.

The timings are within budget on the emulator. Under the design's rules they stay **provisional until the phone run** (Phase 0c, below), which needs the test phone (PLAN.md Q10).

**Recommendation:** keep the shared Swift core (ADR 0007, decision 1), subject to the phone run. Plan for the ICU cost (below): it is the one number close to its limit, and the one that could be cut by about 70%.

## CI results

Green run: [46389498590](https://github.com/RimasBac/roadprint/actions/runs/46389498590), commit `1d76477`. Emulator: x86_64, API 34 (app) and API 29 (core tests). Swift 6.4.3, NDK 30.0.16248370.

| # | Criterion (ADR 0007) | Measured | Limit | Result |
|---|---|---|---|---|
| 1 | Core and tests build for aarch64 and x86_64; tests pass on an emulator | Both ABIs build. On the x86_64 emulator: XCTest 57 tests (1 skipped by design), Swift Testing 224 tests, 0 failures | all pass | **PASS** (aarch64 run: phone, pending) |
| 1′ | Same suite on Linux with Swift 6.4.3 (compiler drift) | 57 + 224 pass | all pass | **PASS**: no 6.4.3-only failures |
| 2 | Same results as Linux | Covered by the core goldens on the emulator: export GPX, map scene, projection, FNV-1a, terrain noise, processed I-80 trip (byte for byte), Brenner raster thumbnail, ICU tailoring. Also, in the app, a release-build processed trip equals the committed golden: `tripMatchesGolden: true` | identical | **PASS** (arm64: phone, pending) |
| 3 | Brenner terrain render ≤ 2 s | Slowest of 5: 1,030 ms and 1,408 ms in two runs (medians 888 and 1,380 ms) | ≤ 2,000 ms on the phone | PROVISIONAL |
| 4 | Native size ≤ 25 MB per ABI | arm64-v8a, stripped, `gzip -9`: **22.23 MB** (`libRoadPrintBridge.so` 21.77 MB + `libc++_shared.so` 0.46 MB) | ≤ 25.00 MB | **PASS** |
| 5 | Cold index load ≤ 500 ms | 280 ms and 95 ms in two runs, after a library load of 37 ms | ≤ 500 ms on the phone | PROVISIONAL |
| 5b | Library loads in an app; all bridge calls return | `ok: true` | no crash or exception | **PASS** |

Run-to-run emulator noise is large: index load ranged from 95 to 280 ms, and median processing from 133 to 541 ms. That supports the rule that only the phone decides timings.

### Size breakdown (arm64-v8a)

| What | Raw | `gzip -9` |
|---|---|---|
| Shipped: `libRoadPrintBridge.so` (core, Swift runtime, Foundation and ICU, linked statically) | 55.9 MB | 21.77 MB |
| Shipped: `libc++_shared.so` | 1.4 MB | 0.46 MB |
| **ICU share** (`lib_FoundationICU.so`, in a dynamic build used only for measuring) | 40.0 MB | **15.61 MB** |
| Rest of the dynamic build: Foundation (4 libs), `libswiftCore`, Concurrency, StringProcessing, Dispatch and others (bridge code and `libc++` not included) | — | 8.57 MB |
| Data files (`places`, `roads`, `areas`), excluded from the limit | 4.7 MB | 4.40 MB |
| `bundletool get-size total`, whole app, arm64-v8a MAX | — | 27.51 MB |

- **ICU is 70% of the native size.** Without it, the core would add about 6.6 MB (shipped static size minus ICU) to 9.6 MB (the dynamic build minus ICU, without the static linker's dead-code removal). The calls that need ICU are listed in the design's Problem 2: `ISO8601DateFormatter`, `Calendar`/`TimeZone`, and `uppercased(with:)`. Moving them to `FoundationEssentials` equivalents is the known mitigation, if size ever matters.
- **Installed size is a new observation, not an ADR criterion.** With libraries stored uncompressed in the APK (`extractNativeLibs=false`, the modern default), the native code takes about 57 MB on the device. Play downloads it compressed (27.5 MB for the whole app). Dropping ICU would cut the installed size by about 40 MB. Worth weighing in Phase 1.

## Toolchain workarounds needed (maintenance signal)

1. **Resource bundles on Android.**
   - Problem: Swift 6.4's build system leaves no resource bundle next to an Android test runner, and its generated `Bundle.module` looks for `<Package>_<Target>.bundle` (not `.resources`). See the diagnosis in run [46388070027](https://github.com/RimasBac/roadprint/actions/runs/46388070027).
   - Workaround: CI builds the two bundles and copies them next to the runner.
   - The app is not affected: it passes data through `init(data:)`.
2. **SDK selection.** The action's `swift-sdk` output is a per-target ID. Building several ABIs needs the bundle ID (`swift-6.4.3-RELEASE_android`) with `--triple`.
3. **Test runner names.** Swift 6.4 names the runner `<Target>-test-runner` with `<Target>.so`, not `.xctest`. The phone script handles both.
4. **Logcat tag padding** (a bug in the spike's own script, now fixed).

None of these needed a change to the core's sources. All four sit in CI and scripts.

## Cost signals

- **CI:** about 8 minutes wall time per run; about 15 runner-minutes over 4 parallel jobs (free for this public repo).
- **Kotlin fallback effort:** `RoadPrintCore/Sources` is 7,021 lines and `RoadPrintCore/Tests` is 4,511 lines (at `1d76477`). A port means rewriting all of it in Kotlin and then keeping two cores in step forever. The goldens added in Phase 0 (PR #132) would be the shared spec.

## Phone run (Phase 0c)

Pending: the board doesn't have a test phone yet (PLAN.md Q10). When it does:
1. Download `spike-apk` and `core-tests-arm64` from the latest green `android-spike` run.
2. Install the APK (`adb install app-debug.apk`), open "RoadPrint spike", and copy the JSON from the screen. Run it 5 times (force-stop between runs) for the cold-start numbers.
3. Run `bash android/spike/scripts/run-core-tests-on-device.sh <unzipped core-tests-arm64>` from Git Bash with the phone connected. Both runs must exit 0.
4. Fill in this section. Criteria 3 and 5 become PASS or FAIL, and the arm64 parts of criteria 1 and 2 become PASS or FAIL.

Note: CI artifacts are kept for 7 days. Re-run `android-spike` from the Actions tab (`workflow_dispatch`) to get fresh ones.
