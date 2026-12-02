# ADR 0009: One feature, two apps — how shared features are built

- Date: 2026-12-01
- Status: **Accepted.** The board allowed the no-visual-change iOS swaps of §4 before the launch (2026-12-02); AGENTS.md §7.9 records the exception.
- Owner: CTO. Related: AGENTS.md §2, §7, §7b; ADR 0007 (Android app); docs/android/PARITY_PLAN.md.

## Context

The Android app now does what the iPhone app does (docs/android/PARITY_PLAN.md). The board wants every later feature built once and shipped on both, with little duplicated work. An architecture review on 2026-12-01 found where the cost sits today:

1. **Logic in two copies.** About 650 lines of iOS app logic now also exist as core display types, for example `ShareCardMetrics` and `ShareCardGeometry`, `MyMapLogic` and `MyMapRules`, and `CardVideo.Timing` and `CardVideoTiming`. AGENTS.md §7.9 keeps iOS on its own copy until after the launch.
2. **A hand-written bridge.** Each Android core call is edited in five places: an `AndroidCore` method, a `@_cdecl` shim, a Kotlin `external fun`, hand JSON parsing in `CoreRepo.kt`, and a test. About 480 string-keyed JSON reads in Kotlin have no compile-time link to the Swift types.
3. **Hand-copied strings.** `strings.xml` is a copy of the String Catalog with Android wording. One copy bug already broke a build.
4. **Drawing constants in two places.** Night Highway, Road Atlas and the My map card have no card tokens. Their numbers are literals in both `ShareCard.swift` and `ShareCardArt.kt`.
5. **Drift found late.** No test ties the two apps together. Parity audits find gaps after the fact.

## Decision

A feature is built in this order. The core decides; each app only draws.

1. **Core first.** Rules, display values and screen state go into a display type in `RoadPrintCore`, Foundation only, with tests (AGENTS.md §7.9). Card art is laid out in the core where it is a fixed picture; Print already works this way through `PrintCardLayout`.
2. **One bridge contract.** The Android facade exposes core types as JSON. Their shape is pinned by contract fixtures (§3.1), and later generated into Kotlin (§3.2).
3. **Both apps in one PR or one issue.** The issue form `.github/ISSUE_TEMPLATE/feature.yml` splits a feature into core, iOS and Android parts. The PR template carries the parity checklist.
4. **Generated, not copied.** Design tokens are generated today (`Tools/design/gen-tokens.mjs`). Card tokens for every card, and Android strings, follow (§3.3, §3.4).

### 3. Changes, in order

| # | Change | iOS app touched? | Status |
|---|---|---|---|
| 3.0 | Twin guard: `Tools/ci/twins.json` lists the pairs; `Tools/ci/check-twins.mjs` (run by check.sh) fails a PR that changes one side only, unless its body says `twin-ok: <reason>`. Also the PR template, the issue form, and Android CI paths covering `RoadPrintCore/**`, `Design/**`, `App/Resources/**`, `App/Assets.xcassets/**` and `App/Localizable.xcstrings`. | No | Done |
| 3.1 | **Contract fixtures.** A Linux test calls every facade operation on fixed inputs and compares the output with `android/contract/fixtures/*.json`. A JVM unit test in the Android app parses the same files. A change to a core display type fails until both sides agree. | No | Done: 16 fixtures (`android/contract/`), Linux test in `android-core-facade`, JVM test in the new `unit` job |
| 3.2 | **Typed bridge.** One JNI entry point, `call(name, json, blob)`; `Codable` request and response types; Kotlin `@Serializable` classes generated from the Swift types; a contract version checked at open; typed errors in place of message prefixes. | No | Partly: `@Serializable` Kotlin classes for every operation (`core/contract/`), strictly checked against the fixtures; CoreRepo decodes with them. The card and My map renderers still read JSON, and the single JNI entry point and generator are still to do |
| 3.3 | **Android strings generated from the String Catalog.** A map of key → iOS source text, plus Android overrides ("phone" for "iPhone"). Fails on stale keys, Apple wording, or placeholder mismatches. | No (reads the catalog) | Done: `Tools/strings/gen-android-strings.mjs` with `android/strings/map.json`, checked by check.sh |
| 3.4 | **Card tokens for Night Highway, Road Atlas, the My map card and the heat lines**, generated for Swift and Kotlin. | Generated file only | Planned |
| 3.5 | **Third copies moved into the core.** Route trimming, road-sign choice and fit, Terrain ribbon runs, and share-sheet Pro gating through `ProPolicy`. | No | Partly: Terrain ribbon runs moved into the core (`TerrainRibbonRuns`) |
| 3.6 | **Card draw lists.** The Print approach applied to Night Highway, Road Atlas and the My map card. Each app runs one small executor. | Later | After the launch |

### 4. iOS adoption (board decision, 2026-12-02: no-visual-change swaps allowed now)

The cheapest long-term fix for item 1 of the context is for iOS to use the core types and delete its copies. Until then, the twin guard keeps both copies changing together.

**Recommendation.** Keep AGENTS.md §7.9 for anything that changes what iOS shows. If the launch is more than about four weeks away, allow one exception now: **swaps with no visible change** for code that is already identical in both copies. That code is `CardVideo.Timing`/`CardMotion`, `ShareCardMetrics`, `ShareCardElevation`, `needsProcessing`, `roadName`/`placesLine` and `MyMapLogic`. Each swap is its own PR, with macOS CI and a screenshot comparison. Otherwise, make these swaps the first milestone after the launch (1.0.1).

## Consequences

- A new feature costs one core change, plus two thin app changes that only draw. The bridge and the strings stop being hand-copied as 3.2 and 3.3 land.
- Until iOS adopts the core types, some PRs need a `twin-ok:` line. An empty `twins.json` means the apps have converged.
- Contract fixtures add review work whenever a display type changes. That is the point: each such change is visible on both sides.
