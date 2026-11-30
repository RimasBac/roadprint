# Stage 8: Intermediate Zoom Out Review

**Target:** `docs/designs/android-phase0-spike.md` (full file, lines 1–263, not yet edited)
**Reviewer:** `egm-zoom-out` (fresh context), with the Stage 5–7 reports. Status: completed.

**Verdict:** the core shape is right: a throw-away app, a byte-array bridge, CI-only builds, and reuse of `init(data:)` and the fixtures. But accepting every Stage 5–7 request would double the spike, and most of the growth lands on the throw-away golden harness. Move determinism into the core test suite instead.

| # | Severity | Finding | Fix |
|---|---|---|---|
| A1 | Major | Determinism belongs in the core suite. The suite already holds committed goldens: export GPX byte-exact, map scene within a tolerance, projection within 1 µm, the FNV-1a reference vector, and the `waterHash`/`valueNoise` numpy reference. `core-on-android` runs all of them. The real gaps: a processed-trip export golden, a terrain raster golden, a `de_DE` "ß" case, an archive file name | Add those 4 as core tests with committed goldens. Delete `rp-golden`, the hashing in the app, the hash check and the `out/golden` artifact. Rule: no core *source* changes; added tests are allowed. The goldens become the spec a Kotlin port would need too |
| A2 | Major | Filter each criterion by whether it tells the two options apart. Drawing, PNG decoding, the 4.7 MB of assets and iPhone/Android equality are the same under both options | Mapping table with a "discriminates?" column. Drop heat. `SceneView` becomes an optional sanity check. Assets are reported, not counted |
| A3 | Major | Two exits: a CI **fail** is decisive, a CI **pass** is provisional until the phone. Order 0a (core on Android + bridge links + library sizes), then 0b (app, timings, AAB), then 0c (phone) | State the rule. Order the phases so the cheapest disqualifier runs first |
| A4 | Major | Decide the hard-fail and known-mitigation rules in advance, so a 30 MB result doesn't trigger two cores over something dropping ICU would fix | A "known mitigation, estimated effect" column. The per-library list shows how much is ICU. The ICU-free core is a code audit, not a second build |
| A5 | Major (K2 downgraded) | arm64: run the same core test binary on the phone, not goldens embedded in the APK. Compiler drift vs platform drift: one extra Linux `swift test` with 6.4.3 | `bridge` builds the aarch64 test bundle as an artifact; the phone step pushes and runs it. Add a `core-linux-6.4.3` job |
| A6 | Major (disagrees with Z5, K8) | `continue-on-error` only turns a real failure green. No summary job is needed | Remove `continue-on-error`. Three independent job statuses. The PASS rule is applied by hand in `SPIKE_REPORT.md` |
| A7 | Nit | Delete the spike code after the decision | Delete `android/spike` and `android/core-bridge` then. Phase 1 creates `RoadPrintCoreAndroid` fresh. Narrow the paths. Don't trigger on `RoadPrintCore/**` |
| A8 | Nit | The Kotlin-port side and a maintenance signal are missing | Report: a port cost estimate, CI minutes, the toolchain workarounds needed |
| A9 | Nit | Free data: `MainRoadTests` already prints an index-load time. The Brenner route exists in `TerrainCardTests.planBrennerChoosesZoom10` | Use both |

**Correction to K2:** only `projection-golden.json` is checked on iOS (`RoadPrintTests/ProjectionGoldenTests.swift`). The export and map-scene goldens are checked only on Linux. iOS-vs-Android equality is a product contract that applies to both options: defer it to Phase 1, following the `ProjectionGoldenTests` pattern.

## Accept / defer / reject (the reviewer's recommendation)

- **Stage 5:**
  - Accept: Z1 (in the A2 form, with the Brenner route), Z2 (risk 5 only), Z3 (with A1's refinement), Z4 (state the gap), Z6, Z7, Z8, Z9, Z10 (one table of pins), Z11.
  - Defer: Z4's iOS check.
  - Reject: Z2's Alternative F as a replacement; Z5 (replaced by A6).
- **Stage 6:** accept C1, C2 (the max of N, provisional), C4, C5 (through A5), C6 (one line), C7 (arm64-v8a against 25 MB), C8–C14. C3 is handled by A6.
- **Stage 7:**
  - Accept: K1 (A2 + A3 form), K4 and K7 (as core tests), K6, K9, K10 (minus the alternative), K11, K12 (as the Linux 6.4.3 run), K13, K14 (minus the core path trigger).
  - Partly accept:
    - K2: downgrade to Major and defer the iOS goldens.
    - K3: downgrade to Major and keep about 5 risk rows.
    - K5: build tiles outside the timer, use Brenner. Repeated cold starts and p95 wait for the phone.
    - K8: a pass rule applied by hand, not automatic classification.
