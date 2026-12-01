# Android ↔ iPhone parity plan

The board asked (2026-11-30) to keep adding features until the Android app matches the iPhone app. The reference is [PARITY_SPEC.md](PARITY_SPEC.md), written from the iOS code: every screen, string, state and design value. The batches follow its §14. Each batch is built in CI, smoke-tested on an emulator with screenshots, and kept shippable.

| Batch | Scope | Status |
|---|---|---|
| B0 Shell and design | Drive / Map / You tabs, tab bar hidden while recording, Night/Day themes, Inter and Barlow Condensed, RPType, buttons / card / stats / section titles, first launch, loading, iOS app icon and BrandMark | done |
| B1 Drive and recording | Start/End, location dialogs (off, precise off), timer, waiting for GPS (15 s), finishing overlay, last trip card with road sign, career line, all trips by month, recovery sheet (forgot to end, interrupted) | done |
| B2 Trip detail and summary | Map renderer as iOS MapSceneRenderer, stats row with road sign, notes, places line, elevation chart with scrubbing, career line and bar (animated on the summary), delete, full-screen "Trip complete" after End | done |
| B3 You and data | Your data (export JSON + GPX to the share sheet, import with the preview sheet and alerts), Privacy policy and Support links, Delete all data, Location access "Off". The Pro section waits for B6; iCloud sync has no Android twin (board decision, PARITY_SPEC §12) | done |
| B4 Share cards | Night Highway and Road Atlas pictures (1080 × 1920 PNG), the share sheet with swipeable preview and style strip, Share trip card on the trip screen | Night Highway and Road Atlas done; Print next |
| B5 My map | Heat map with night glow, area / period / year / place / road filters (free: last 30 days, filters locked), legend, stats, top roads, Share my map card | done (Pro filters behind the B6 entitlement; debug builds can switch Pro on) |
| B6 Pro | Paywall, Play Billing via RevenueCat, gates, 3rd-trip prompt (needs the board's Play products, after the iOS launch) | waiting for the board; until then "Pro isn't available" |
| B7 Video and Terrain | MP4 card video, Terrain tiles, cache and card | |

## Core additions

The display logic lives in `RoadPrintCore`, so both apps can use it (AGENTS.md §7.9). Each of these mirrors iOS app code today; iOS moves onto them after the App Store launch.

- `TripDisplay`: row and detail values, career (`CareerDisplay`), elevation profile (`ProfileDisplay`), road names, places lines, summit names.
- `ShareCardDisplay`, `ShareCardGeometry`, `ShareCardElevationShape`: the Night Highway and Road Atlas card values and layout (iOS `ShareCard.swift`).
- `MyMapDisplay`, `MyMapCardDisplay`, `HeatWorldArea`, `HeatTripInfo`, `HeatMapFilter`, `MyMapRules`: My map (iOS `MyMapView.swift`, `MyMapCard.swift`). Named apart from the iOS app's own types until iOS adopts them.
- Facade (`android/core-android`): `overview`, recovery (`endAtStop`, `endAtLastPoint`), `exportNames` / `exportJSON` / `exportGPX`, `importPreview` / `applyImport` / `cancelImport`, `deleteAll`, `shareCard`, `myMap`, `myMapCard`.

Known Android-specific wording: "this phone" replaces "this iPhone", and "Android stopped the app" replaces "iOS stopped the app". Import errors cross JNI as keys (`import:corrupt`) and become the app's own strings.
