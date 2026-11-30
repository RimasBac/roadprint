# Consolidated Goldfish Review: Android Phase 0 spike

**Target:** `docs/designs/android-phase0-spike.md`
**Mode:** consolidated, run on 2026-11-30. Each stage used fresh-context reviewers, with no history from the drafting conversation.
**Sequence:**
1. Stages 5–8 reviewed revision 1.
2. Their findings were resolved into revision 2, because Stage 8 recommended a structural change.
3. Stage 9 reviewed revision 2's implementation plan.
4. Revision 3 resolves Stage 9.

There was no re-audit of revision 3. The first CI run of PR 2 and PR 3 is its practical check.

| Stage | Report | Reviewers | Result |
|---|---|---|---|
| 5 Initial zoom-out | [zoom_out_report.md](zoom_out_report.md) | zoom-out | 0 blockers, 7 major, 4 nits |
| 6 Comprehension | [comprehension_report.md](comprehension_report.md) | comprehension (document only) | 7 major, 7 nits |
| 7 Critic | [critic_report.md](critic_report.md) | design, structural, style | 3 blockers, 10 major, nits |
| 8 Intermediate zoom-out | [intermediate_zoom_out_report.md](intermediate_zoom_out_report.md) | zoom-out (with reports 5–7) | Structural redirect, A1–A9 |
| 9 Implementation readiness | [implementation_readiness_report.md](implementation_readiness_report.md) | readiness, codebase details, style | 6 blockers, 9 major, nits |
| Resolution | [goldfish_review_report.md](goldfish_review_report.md) | Elephant | All findings resolved, deferred or contested with reasons |

## What changed because of the review

1. **The spike's question became honest.** A criteria table maps each ADR 0007 criterion to what is measured, the deviation, whether it tells the two options apart, and a result rule. A CI fail is decisive. A CI pass is provisional until the phone run. The cheapest disqualifiers run first.
2. **Determinism moved into the core test suite.** The plan no longer uses a throw-away hash harness. Four permanent tests with committed goldens (generated on x86_64 Linux, Swift 6.2.4, debug) become the spec a Kotlin port would also need. The app adds one byte-for-byte check against the committed golden.
3. **The size measurement became exact.**
   - Libraries are stripped once.
   - The criterion number is the sum of `gzip -9` sizes for arm64-v8a, in bytes, against 25,000,000.
   - The ICU share comes from a second, dynamic build used only for measuring.
   - The bundletool MAX and the data files are reported beside it.
4. **Tooling became consistent.** The tests and the measured library use one SDK and NDK. Actions are pinned by SHA, and NDK 30 is exported to the environment.
5. **Phone checks work in practice.** Both XCTest and Swift Testing runs are done, with the right file name, collected libraries, Git Bash path handling, and the execute bit set.
6. **The scope shrank.** Heat, map scene, Compose and the golden harness were removed. The spike code is deleted after the decision.

## Contested or deferred (with reasons)

- **`RoadPrintCore/**` as a spike trigger: contested.** It would run emulators on every core PR, against AGENTS.md §4.
- **Alternative F (`adb` only) as a replacement: contested.** It can't measure APK size or JNI loading.
- **iPhone-vs-Android goldens: deferred to Phase 1.** This applies to both options. Only `projection-golden.json` runs on iOS today.
- **Repeated cold starts and p95 on the emulator: deferred to the phone.** Emulator timings are never decisive.
- **JNI vs `swift-java` (ADR 0007 decision 3): deferred to Phase 1.**

## Residual risks the board accepts by approving

- The skip action's interface is used as read from its `action.yml` at the pinned SHA. If it differs at run time, the result is "not measured: toolchain".
- Whether `--static-swift-stdlib` works for `--build-tests` on Android is unknown. The fallback is specified.
- Floating-point results may differ between debug and release builds. The goldens are made in debug, as `core-tests` runs, while the app's bridge is release. `tripMatchesGolden` in the app shows whether that matters.
