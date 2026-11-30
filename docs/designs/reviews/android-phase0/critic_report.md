# Stage 7: Critic Review

**Target:** `docs/designs/android-phase0-spike.md` (FeatureRange, lines 1–127)

## Reviewer Status

| Reviewer | Standard | Status |
| --- | --- | --- |
| `egm-design` | feature-spec-standard | completed |
| `egm-structural` | feature-spec-standard | completed |
| `egm-style` | persona rules | completed |

## Prioritized Findings

### K1. The spike redefines ADR 0007's exit criteria without saying so, but still promises pass/fail per criterion. Severity: Blocker
* **Lenses:** design B1, structural 2, style B1
* **Scope:** Goals, Non-Goals, CUJ 1, NFR table
* **Problem:**
  * *Criterion 1:* tests run only on x86_64.
  * *Criterion 2:* the ADR names `Bundle.module`, which the spike bypasses.
  * *Criterion 3:* the ADR asks for Compose, the heat scene drawn, Brenner terrain, and a phone. The spike uses a View, counts heat lines, renders I-80 terrain, and runs on an emulator.
  * *Criterion 4:* the ADR asks for `bundletool` with resources and the ICU check. The spike uses gzip on `.so` files only.
  * *Criterion 5:* the ADR asks for a phone; the spike uses an emulator.
  * The board could decide on a test it never agreed to.
* **Fix:** a criteria-mapping table covering ADR wording, what's measured, the deviation, the result state (PASS / FAIL / PROVISIONAL / NOT MEASURED) and what closes the gap. Use those result states everywhere. Say that the decision waits for real-phone numbers, or that the board waives this.

### K2. The determinism check compares the wrong pair of platforms, and arm64 is never run. Severity: Blocker
* **Lenses:** design B2, style M3 and N3, zoom-out Z4
* **Problem:** the goldens come from Linux x86_64, and Android runs only on the x86_64 emulator, so the arm64 library is never executed. aarch64 FMA contraction and the difference between bionic libm and glibc can change the last bits. The product contract is iOS against Android. The heading "Why the outputs are deterministic" states as fact what the spike is meant to test.
* **Fix:** compare against goldens committed and checked on iOS (`export-golden.gpx`, `map-scene-i80-golden.json`) as well. Embed the golden values in the APK so the real phone checks arm64. Mark arm64 PROVISIONAL until then. Rename the heading to "How the inputs are fixed".

### K3. There's no Risks & Mitigations section. Severity: Blocker (standard)
* **Lenses:** structural 1, design M2
* **Missing:** emulator and KVM flakiness, noisy runner timings, toolchain availability, dependence on the skip action, supply chain (third-party actions, downloaded SDK/NDK, checksums), partial-failure reporting, inconclusive results near limits, the spike APK passing as the product, artifact retention on a public repo.
* **Fix:** a Risk / Effect / Mitigation table, which also says what the report shows when each risk happens.

### K4. "Byte-identical" is stricter than the project's own contract. Severity: Major
* **Lens:** design M1
* **Problem:** `MapSceneTests` compares scenes with a 0.01 tolerance. Equal hashes for the scene and terrain could fail falsely and push the board toward the Kotlin port, which wouldn't be bit-identical either. Hashes alone give no diagnosis.
* **Fix:** trip export JSON byte-identical; scene within 0.01; terrain within a per-channel maximum difference and a share of differing pixels. Upload the Android outputs and report the first difference.

### K5. The timings mostly measure the harness. Severity: Major
* **Lenses:** design M6, style M4, comprehension C2
* **Problem:** the terrain timer includes decoding the trip JSON and building up to 160 synthetic tiles. PNG decoding is missing. The cold start is one sample. Drawing isn't timed. A p95 can't come from 5 samples.
* **Fix:** build the tiles outside the timer and time only `TerrainCard.render`. State that PNG decoding is excluded. Repeat the cold start N times. Report median and max of N, with the max standing in for p95, as PROVISIONAL.

### K6. The size metric matches neither Play nor the ADR. Severity: Major
* **Lenses:** design M5, zoom-out Z1, comprehension C7 and C14
* **Fix:** build an AAB and run `bundletool get-size total` per ABI. Report a per-library breakdown, flag which library is ICU, include the assets, and compare arm64-v8a against 25 MB.

### K7. ICU correctness is untested. Severity: Major
* **Lens:** design M7
* **Problem:** `uppercased(with: Locale(identifier: "de_DE"))`, `TimeZone.current` and UTC `Calendar` are in no compared output.
* **Fix:** add a card-text case ("ß") and an archive file name to the determinism outputs.

### K8. Criterion 1 can be hidden by resource failures. Severity: Major
* **Lenses:** design M8, comprehension C3, zoom-out Z5
* **Problem:** many core tests use `*.bundled()`. With `continue-on-error`, the workflow stays green, and there's no pass rule.
* **Fix:** classify each failure as resource-not-found or other. Define PASS as no failures of the "other" kind. Add a summary job that receives the result of `core-on-android`.

### K9. The rule on core changes contradicts itself. Severity: Major
* **Lenses:** design M9, style M2, zoom-out Z3, comprehension C4
* **Fix:** no core changes in Phase 0. A compile failure is a criterion 1 FAIL, and the other measurements still run where they can.

### K10. ADR decision 3 (JNI vs swift-java) is taken away without saying so, and new actions are added without §8 justification. Severity: Major
* **Lenses:** design M4, structural 3, style M8, zoom-out Z8
* **Fix:**
  * Say that decision 3 moves to Phase 1, and amend the ADR status.
  * Add a §8 line for `skiptools/swift-android-action` and `reactivecircus/android-emulator-runner`, pinned.
  * Add an alternative that runs the core tests without the skip action.
  * Fix "four functions" (there are five).

### K11. The board decision has no link, and the review and merge path isn't stated. Severity: Major
* **Lenses:** design M3, structural 4, style N16
* **Fix:** link the decision record. Name the reviewer and the merge path. Note the change to PLAN.md Phase 0 staffing ("engineer + CTO").

### K12. The Swift version split (6.4.3 vs the repo's 6.2.4 pin, and Xcode) isn't addressed. Severity: Major
* **Lenses:** design M10, comprehension C9, style N5
* **Fix:** say why 6.4.3 and what Phase 1 does with the pin. Optionally build `rp-golden` with 6.2.4 to separate compiler drift from platform drift.

### K13. Overstated or unsupported claims. Severity: Major / Nit
* **Lenses:** style M5, M6, M7, N1, N2, N9, N11, design nits
* **Examples:**
  * "can only run in CI" (should be "will only run in CI").
  * "tens of megabytes" of ICU (unsourced; Goal 5 measures it).
  * "same Skia canvas" (drop it: drawing isn't measured).
  * "no resource folder" (calibrate against Open Question 1).
  * "acceptable size and speed" (give the numbers).
  * "a few dozen lines" (drop it).
  * "would run there" (should be "should run there").
* **Also:** the ICU follow-up needs a threshold and should mention `FoundationXML` and `Calendar`.

### K14. Structure and format. Severity: Nit
* **Lenses:** structural 5–12, style N6, N12, N14, N15
* **Fixes:**
  * Make Future Improvements `##`, and rename the sections to "Problem Statement" and "Proposed Architecture".
  * Move Open Questions after the architecture, and remove the forward reference to the plan.
  * Use one term, "ADR 0007 decision 8", with links.
  * Give the alternatives a consistent format, and give E a verdict.
  * Fix the NFR "Limit" column sources.
  * Quote `Locale(identifier: "de_DE")` as the code has it.
  * Add a failure step to CUJ 1, and an "unknown sources" caveat and a copy option to CUJ 2.
  * Make the RoadPrintCore path a CI trigger.
  * Set a short retention for the APK artifact.
  * Say whether `indexLoadMs` includes `System.loadLibrary`.
  * Change "Elephant-Goldfish review" in the header to "review".
