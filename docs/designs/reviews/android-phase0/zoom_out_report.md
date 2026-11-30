# Stage 5: Initial Zoom Out Review

**Target:** `docs/designs/android-phase0-spike.md` (full file, lines 1–263)
**Reviewer:** `egm-zoom-out` (fresh context). Standard: `zoom-out-standard.md`. Status: completed.

**Verdict:** context is sufficient. Reuse is good: the existing `init(data:)` initialisers, `ExportJSON.encoder()`, the I-80 fixture, and byte-array-only bridge calls. No blockers.

| # | Severity | Finding | Scope | Suggested fix |
|---|---|---|---|---|
| Z1 | Major | The spike silently changes ADR 0007's exit criteria: criterion 1 is non-blocking; criterion 3 uses a plain View (not Compose), counts heat lines instead of drawing them, uses I-80 terrain (zoom 7) instead of Brenner (zoom 10), and doesn't time drawing; criterion 4 uses gzip on `.so` files, not `bundletool`, and leaves out the about 4.7 MB of resources; criterion 5 is emulator-only | Goals, NFRs, Non-Goals vs ADR 0007 | Add a criteria-mapping table (ADR criterion → what's measured → deviation → why). Close the cheap gaps: add the asset sizes, a Brenner-shaped terrain route, and mark gzip as an approximation |
| Z2 | Major | No stated risk justifies the app, JNI and Gradle half of the plan. A smaller design (run `rp-golden` on the emulator with adb) would cover risks 1–4 | The Problem, Technical Plan, items 7, 9–17, 20 | Add risk 5: a Swift `.so` must load into an app process and be callable over JNI (loadLibrary, linker namespaces, static stdlib, `extractNativeLibs=false`, packaged size). Add Alternative F (`rp-golden` over `adb`) with a verdict |
| Z3 | Major | The doc contradicts itself on core changes: line 36 allows an `#if os(Android)` fix; lines 130 and 263 forbid any core change | l.36, l.130, l.263 | One rule: no core changes in the spike. A compile failure is a criterion 1 result |
| Z4 | Major | Determinism is checked Linux against Android, but the product contract is iPhone against Android (Apple Foundation vs swift-foundation; Swift 6.4.3 vs the pinned 6.2.4). The map-scene golden uses a 0.01 tolerance | Problem 3, Goal 3, Technical Plan | State the proxy and the remaining gap. Optionally check the hashes on macOS in Phase 1 |
| Z5 | Major | The job summary can't report criterion 1 (`check-metrics` runs in `app`, which doesn't need `core-on-android`), and `continue-on-error` keeps the run green when core tests fail | CUJ 1, items 19, 21 | Add a final `summary` job with `needs: [core-on-android, app]` and `if: always()` |
| Z6 | Major | The Swift Android SDK is installed two ways (the action, and a manual container install). The tests and the measured `.so` may use different SDK or NDK builds | CI table, item 21 | One install path, or identical pinned versions in both jobs, recorded in the report |
| Z7 | Major | The throw-away code has no end date. The `android/**` path filter will run the spike on every Phase 1 PR. The fate and name of `core-bridge` are unclear (vs `RoadPrintCoreAndroid` in the ADR) | Non-Goals, Future Improvements, item 21 | Narrow the paths. Add an exit step (delete the spike after the decision). Say whether `core-bridge` survives, and align its name |
| Z8 | Nit | The JNI vs `swift-java` question that ADR 0007 gave the spike isn't answered, and the doc doesn't say it's deferred | Alternative A | Say it moves to Phase 1, and note that in the ADR status edit |
| Z9 | Nit | Heat on one route and `SceneView` drawing don't inform the decision | Goal 4, items 6, 15, 16 | Drop heat, or make it N trips. Label these as sanity checks |
| Z10 | Nit | The detailed plan drops to code level, and the pinned versions are scattered | Detailed plan | One table of pinned versions and checksums, "check before implementing" |
| Z11 | Nit | The policy reversal (AGENTS.md, PLAN, ADR) is bundled with the spike | Phase 0.1 | Land Phase 0.1 as its own docs PR |

Passes: context sufficiency, no premature optimisation, reuse of existing APIs and fixtures, a simple data flow, sound reasoning in alternatives A–E.
