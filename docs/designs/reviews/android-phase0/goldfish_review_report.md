# Resolution of Stages 5–8 (revision 2)

**Target:** `docs/designs/android-phase0-spike.md`. Revision 1 was reviewed by Stages 5–8. Revision 2 applies the resolutions below.

**Process note:** the review ran in consolidated mode, with no stops between stages. Stage 8 recommended a structural change: determinism moves into the core test suite. So the findings were resolved before Stage 9, and Stage 9 reviewed revision 2's implementation plan, not one already known to be obsolete.

| Finding(s) | Resolution | Where in revision 2 |
|---|---|---|
| K1, Z1, C1, A2 (criteria redefined silently) | **FIXED.** A criteria table with ADR wording, what's measured, the deviation, whether it discriminates, and a result rule | "ADR 0007 criteria: what Phase 0 measures" |
| A3, C2, K5 (what CI can decide; p95 from 5 samples) | **FIXED.** A CI fail is decisive, a CI pass is provisional. Phases 0a, 0b, 0c, cheapest first. The slowest of 5 stands in for p95, and emulator timings are always PROVISIONAL | Overview, criteria rows 3 and 5, Architecture |
| A1, K4, K7, Alternative D (determinism harness) | **FIXED.** `rp-golden` and the hash pipeline are removed. 4 core tests with committed goldens: processed export (byte-exact), Brenner terrain thumbnail (±2 per channel), and two `CardText.uppercased` cases (ß, and the dotted-i guard). The existing goldens are reused | PR 2, items 5–9 |
| K2, Z4, C5, A5 (arm64; iPhone vs Android) | **FIXED / DEFERRED.** The aarch64 core test bundle is built in CI and run on the phone (0c). iPhone-vs-Android equality is deferred to Phase 1 (only the projection golden runs on iOS today; the correction from Stage 8) | Non-Goals, item 25, `bridge` step 5 |
| K3 (no risks section) | **FIXED** in short form (6 rows) | "Risks & Mitigations" |
| K6, C7, C14, A4 (size metric) | **FIXED.** `bundletool get-size total` per ABI, the per-library sizes with ICU marked, data files reported separately. The arm64-v8a limit includes a "known mitigation" rule | Criteria row 4, items 22 and 24, `app` step 4 |
| K8, C3, Z5, A6 (criterion 1 hidden) | **FIXED** as Stage 8 proposed: `continue-on-error` removed, no summary job, the PASS rule applied by hand, fixture-only failures listed | Criteria row 1, item 26 |
| K9, Z3, C4 (core changes) | **FIXED.** No source changes. Tests and goldens are allowed | Non-Goals |
| K10, Z8 (decision 3, new actions) | **FIXED.** Decision 3 moved to Phase 1 (ADR status edit). §8 lines for both actions, pinned by SHA. "Four functions" is now true (4 exports) | Non-Goals, Pinned versions, item 4 |
| K11 (decision record, merge path) | **FIXED.** The decision record is stated, and the board writes, reviews and merges | Header |
| K12, C9, A5 (Swift 6.4.3 vs 6.2.4) | **FIXED.** A `core-linux-643` job separates compiler drift. Phase 1 decides the repo pin | Item 26, Future Improvements |
| Z2 (risk 5: loading in an app) | **FIXED.** Problem 5 and criterion row 5b. Alternative E covers the `adb shell` design | Problem Statement, Alternatives |
| Z6 (SDK installed two ways) | **FIXED.** The `bridge` job reuses the skip action's toolchain, SDK and NDK. NDK 30 is installed the same way in both jobs | Item 26 |
| Z7, A7 (no end date) | **FIXED.** The spike is deleted after the decision. Paths narrowed. No trigger on `RoadPrintCore/**` | Non-Goals, item 26 |
| Z9 (heat and drawing don't inform) | **FIXED.** Heat and map scene removed. The terrain image is shown as a sanity check | Items 12, 20 |
| Z10 (pins scattered) | **FIXED.** One pinned-versions table | Detailed plan |
| Z11 (policy change bundled) | **FIXED.** PR 1 is docs only | PR 1 |
| A8 (Kotlin side, maintenance) | **FIXED.** The report has a port estimate, CI minutes and the workarounds needed | Item 27 |
| A9 (free data) | **FIXED.** The `MainRoadTests` index-load time is noted. The Brenner route reuses the existing test's points | Criteria row 5, item 7 |
| C8, C10–C13, K13, K14 (wording, structure) | **FIXED.** Why sameness matters, a glossary in the header and Problem Statement, the data files named, calibrated claims ("should run", "not expected"), the Skia claim dropped, `##` levels, section names, alternatives in one format, NFR sources, exact replacement text in PR 1, a CUJ-style phone step with selectable text | Throughout |
| K14 "add `RoadPrintCore/**` as a trigger" | **CONTESTED** (with Stage 8): it would run emulators on every core PR, against AGENTS.md §4. `workflow_dispatch` covers reruns | — |
| Z2 "Alternative F as a replacement" | **CONTESTED:** without an app there's no APK size and no JNI load. It is kept as Alternative E (rejected), with Phase 0a as the cheap part | Alternatives |
| K5 "repeat cold starts N times on CI" | **DEFERRED** to the phone: repeated emulator numbers wouldn't be decisive | Criteria row 5 |

# Resolution of Stage 9 (revision 3)

| Finding | Resolution |
|---|---|
| R1 ICU can't be named in a static build | **FIXED.** A second arm64 build without `--static-swift-stdlib`, used only for measuring (`libs-measure-arm64.txt`). The criterion rule now uses this "ICU share" |
| R2 Unstripped size | **FIXED.** `collect-native-libs.py` strips with `llvm-strip --strip-unneeded`. Gradle `keepDebugSymbols` stops a second strip |
| R3 `libs` path mismatch | **FIXED.** An explicit `<libs-txt>` argument; every path is `out/libs-*.txt` |
| R4 No machine for goldens | **FIXED.** The `core-goldens.yml` dispatch workflow (x86_64, `swift:6.2.4-noble`, debug) writes candidates, following the `MAP_SCENE_OUTPUT_DIR` precedent. The board reviews and commits them |
| R5 Phone test script | **FIXED.** Exact binary name, an XCTest run plus a `--testing-library swift-testing` run, `MSYS_NO_PATHCONV`, `chmod`, libraries collected by the script, and a non-zero test count |
| R6 CI trigger claims | **FIXED.** `static-checks` runs on every PR; `ios-build` and `core-evidence` only after PR 2 |
| R7 Action interface assumed | **FIXED.** Inputs and outputs listed in the pins. A fallback through `swift sdk list`. A `jni.h` check. A "not measured: toolchain" rule. The `--swift-sdk` + `--triple` form cited from swift.org |
| R8 NDK home | **FIXED.** `ANDROID_NDK_HOME`/`ROOT` exported to `$GITHUB_ENV`; revision printed |
| R9 `summarize.py` rules | **FIXED.** File formats, formulas and the 25,000,000-byte limit defined. `test_summarize.py` with 4 cases |
| R10 Bridge types and signatures | **FIXED.** Types, the 4 exports, error returns and the `processGPX` steps spelled out |
| R11 Criterion 2 may go unmeasured | **FIXED.** The app compares with the committed golden (`tripMatchesGolden`). Rule: "not measured" if both checks are unavailable. Rule 1 now covers core bundled resources |
| R12 Search dirs vague | **FIXED.** An exact `find` command plus an ELF machine check |
| R13 Locale test proves nothing | **FIXED.** Replaced with `icuLocaleTailoringIsPresent` (`tr_TR`, "İ"), which fails without ICU data |
| R14 Red `core-on-android` | **FIXED.** Stated as an expected spike result, not a PR blocker |
| R15 Item 27 has no PR; NDK "pinned" | **FIXED.** A report commit (item 31). The NDK is marked floating within 30, with the revision recorded |
| Nits | **FIXED:** thumbnail definition and its unit test, `compareBytes` details, `updatedAt` comment, `AreaNamer` note, job name, `concurrency` syntax, `pipefail`-safe `yes`, trigger reason, wording. **CONTESTED:** widening triggers to `RoadPrintCore/**` (same reason as K14) |
