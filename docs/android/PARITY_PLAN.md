# Android ↔ iPhone parity plan

The board asked (2026-11-30) to keep adding features until the Android app matches the iPhone app. The reference is [PARITY_SPEC.md](PARITY_SPEC.md), written from the iOS code: every screen, string, state and design value. The batches follow its §14. Each batch is built in CI, smoke-tested on an emulator with screenshots, and kept shippable.

| Batch | Scope | Status |
|---|---|---|
| B0 Shell and design | Drive / Map / You tabs, tab bar hidden while recording, Night/Day themes, Inter and Barlow Condensed, RPType, buttons / card / stats / section titles, first launch, loading, iOS app icon and BrandMark | done |
| B1 Drive and recording | Start/End, location dialogs (off, precise off), timer, waiting for GPS (15 s), finishing overlay, last trip card with road sign, career line, all trips by month, recovery sheet (forgot to end, interrupted) | done |
| B2 Trip detail and summary | Map renderer as iOS MapSceneRenderer, stats row with road sign, notes, places line, elevation chart with scrubbing, career line and bar (animated on the summary), delete, full-screen "Trip complete" after End | done |
| B3 You and data | Your data (export JSON + GPX to the share sheet, import with the preview sheet and alerts), Privacy policy and Support links, Delete all data, Location access "Off". The Pro section waits for B6; iCloud sync has no Android twin (board decision, PARITY_SPEC §12) | done |
| B4 Share cards | Night Highway, Road Atlas and Print pictures (1080 × 1920 PNG; Print on Night sky / Bright sky / your photo / Clear sticker, ink from the backdrop, Details menu), the share sheet with swipeable preview and style strip, Share trip card on the trip screen | done |
| B5 My map | Heat map with night glow, area / period / year / place / road filters (free: last 30 days, filters locked), legend, stats, top roads, Share my map card | done (Pro filters behind the B6 entitlement; debug builds can switch Pro on) |
| B6 Pro | Paywall, Play Billing via RevenueCat, gates, 3rd-trip prompt (needs the board's Play products, after the iOS launch) | waiting for the board; until then "Pro isn't available" |
| B7 Video and Terrain | MP4 card video (MediaCodec, 1080 × 1920, 30 fps, 5 s), Terrain tiles (ADR 0006; INTERNET permission for the tiles only), 200 MB tile cache purged by Delete all data, the Terrain card and its states | done (both are Pro: until B6 they open "Pro isn't available"; debug builds can switch Pro on) |

## Core additions

The display logic lives in `RoadPrintCore`, so both apps can use it (AGENTS.md §7.9). Each of these mirrors iOS app code today; iOS moves onto them after the App Store launch.

- `TripDisplay`: row and detail values, career (`CareerDisplay`), elevation profile (`ProfileDisplay`), road names, places lines, summit names.
- `ShareCardDisplay`, `ShareCardGeometry`, `ShareCardElevationShape`: the Night Highway and Road Atlas card values and layout (iOS `ShareCard.swift`).
- `MyMapDisplay`, `MyMapCardDisplay`, `HeatWorldArea`, `HeatTripInfo`, `HeatMapFilter`, `MyMapRules`: My map (iOS `MyMapView.swift`, `MyMapCard.swift`). Named apart from the iOS app's own types until iOS adopts them.
- `CardVideoTiming` / `CardVideoPlan`: the card video's frames (iOS `CardVideo.Timing`).
- Facade (`android/core-android`): `overview`, recovery (`endAtStop`, `endAtLastPoint`), `exportNames` / `exportJSON` / `exportGPX`, `importPreview` / `applyImport` / `cancelImport`, `deleteAll`, `shareCard`, `myMap`, `myMapCard`, `printLayout` (with a JNI text measurer calling back into Kotlin), `terrainPlan` / `terrainRender`.

Known Android-specific wording: "this phone" replaces "this iPhone", and "Android stopped the app" replaces "iOS stopped the app". Import errors cross JNI as keys (`import:corrupt`) and become the app's own strings.

## Still open

- B6 Pro: Play Billing and the paywall wait for the board's Play products after the iOS launch.
- `docs/privacy.html` and the Play data-safety answers must describe the Terrain tile requests (ADR 0006 point 3) before an Android release.
- Audit items done since: in-app browser for Privacy/Support, layouts at every text size (fit-or-stack rows, shrink-to-fit numbers, chart at XXL), Reduce Motion, the map's spoken description, the timer while finishing, the share-sheet polish (EXIF photos, Clear checkerboard, blur matching iOS, haptics, spinners, accessibility roles). Left: large-text screenshots of the summary screen, and the centred lone Done button on a route-less summary.
- The CI emulator renders in the guest (`-gpu guest`): the host SwiftShader path crashed the emulator on the full My map screen. Each section rendered alone; worth a check on a real phone.
