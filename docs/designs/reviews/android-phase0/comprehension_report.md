# Stage 6: Comprehension Test

**Target:** `docs/designs/android-phase0-spike.md` (FeatureRange 1–127, DetailedRange 128–263). The reviewer read the document alone.
**Reviewer:** `egm-comprehension` (fresh context). Status: completed.

## What this proposes

A short, disposable experiment ("spike") to test whether RoadPrint's existing Swift core library, `RoadPrintCore`, can run on Android with acceptable binary size, speed and output that matches Linux byte for byte. It builds:

- a Swift package, `android/core-bridge`, with a facade (`SpikeFacade`), a small JNI layer that passes byte arrays, and a Linux tool (`rp-golden`) that writes reference "golden" outputs;
- a minimal Kotlin Android app with no libraries, which loads the bundled data, times the core calls, hashes three outputs and draws the map scene on a plain `Canvas`;
- a three-job GitHub Actions workflow (core tests on an emulator, the bridge build, the app build and emulator run) that compares hashes and writes a pass/fail summary per ADR 0007 criterion.

The results go into `SPIKE_REPORT.md`. The board then picks between keeping a shared Swift core and porting the core to Kotlin.

## How the existing system works, per this document

`RoadPrintCore` is a Swift package that builds for iOS and Linux. It finds its bundled place, road and area data through `Bundle.module`, but it can also load that data from raw `Data` initialisers. It relies on Foundation date and locale APIs, which pull in ICU. Its privacy trim and terrain rendering use hash functions whose output must be the same on every platform. The repo pins Swift 6.2.4 for Linux core tests, and existing CI has `core-tests` and `ios-build` checks. Implementation agents ("Paperclip agents") run on a 4 GB Linux aarch64 server, and the board works on Windows. A rule banned Android work before the iOS launch until this decision.

## Findings

| # | Severity | Finding | Scope |
|---|---|---|---|
| C1 | Major | The five ADR 0007 criteria are never listed in one place. Goal 4 and the NFR table disagree: criterion 3 covers process, scene, heat and terrain in Goal 4, but only terrain has a limit, and heat has no row | Overview, Goals, NFRs, item 19 |
| C2 | Major | "≤ 2 s p95" can't be computed from 5 samples. The doc doesn't say whether the median or the max is compared with the limit | NFR terrain row |
| C3 | Major | Criterion 1 never reaches the summary: `check-metrics.py` has no input carrying the `core-on-android` result | CUJ 1, items 19, 21 |
| C4 | Major | The rule on core changes contradicts itself (Non-Goals vs line 130 vs the Verification Plan) | Non-Goals, l.130, Verification |
| C5 | Major | Determinism is proven only on x86_64. The arm64-v8a library that phones use is never run, and the doc doesn't say whether x86_64 stands for arm64 or arm64 is deferred | Goal 3, item 21 |
| C6 | Major | The layout of the `native` artifact isn't stated (`out/jniLibs/<abi>`, `out/golden`). The two jobs may not agree on paths | items 18, 21 |
| C7 | Major | The NFR measures `lib/arm64-v8a/`, item 19 measures every ABI. Which ABI is compared with 25 MB? | NFR size row, item 19 |
| C8 | Nit | Why byte-identity matters is never stated | Problem 3 |
| C9 | Nit | Swift 6.2.4 vs 6.4.3: is the core known to compile on 6.4.3? Compiler failures and Android failures aren't told apart | Problem 4, CI |
| C10 | Nit | Undefined terms: board, Paperclip agents, EGM, "decision point 8", Q10, `.rpgeo`/`.rppl`. The three data files are first named only in item 15 | throughout |
| C11 | Nit | Unexplained values: 1080×1270, land cover 360×180, a formula that refers to a test the reader can't see | items 6, 8, 15 |
| C12 | Nit | API 29 vs API 34 emulators, with no reason given | CI table, item 21 |
| C13 | Nit | Item 2 gives a summary, not the exact text | item 2 |
| C14 | Nit | How the spike would show ICU's share of the size isn't specified | Future Improvements, item 19 |
