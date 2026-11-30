# Android ↔ iPhone parity plan

The board asked (2026-11-30) to keep adding features until the Android app matches the iPhone app. The reference is [PARITY_SPEC.md](PARITY_SPEC.md), written from the iOS code: every screen, string, state and design value. The batches follow its §14. Each batch is built in CI, smoke-tested on an emulator with screenshots, and kept shippable.

| Batch | Scope | Status |
|---|---|---|
| B0 Shell and design | Drive / You tabs (Map arrives with B5), tab bar hidden while recording, Night/Day themes, Inter and Barlow Condensed, RPType, buttons / card / stats / section titles, first launch, loading, iOS app icon and BrandMark | in progress (PR after #135) |
| B1 Drive and recording | Start/End, location dialogs (off, precise off), timer, waiting for GPS (15 s), finishing overlay, last trip card with road sign, career line, all trips by month, recovery sheet (forgot to end, interrupted) | in progress |
| B2 Trip detail and summary | Map renderer as iOS MapSceneRenderer, stats row with road sign, notes, places line, elevation chart with scrubbing, career line and bar (animated on the summary), delete, full-screen "Trip complete" after End | in progress |
| B3 You and data | Restore Pro / data / sync sections, export (JSON + GPX), import with preview, delete all data, privacy and support pages | next |
| B4 Share cards | Night Highway, Road Atlas, Print (backdrops, photo, sticker), PNG export and share | |
| B5 My map | Heat map, area / period / filters, legend, stats, top roads, share my map | |
| B6 Pro | Paywall, Play Billing via RevenueCat, gates, 3rd-trip prompt (needs the board's Play products) | |
| B7 Video and Terrain | MP4 card video, Terrain tiles, cache and card | |

Core additions so far: `TripDisplay` row/detail values, career (`CareerDisplay`), elevation profile (`ProfileDisplay`), road names, places lines, summit names; facade `overview`, recovery (`endAtStop`, `endAtLastPoint`).

Known Android-specific wording: "this phone" replaces "this iPhone", and "Android stopped the app" replaces "iOS stopped the app".
