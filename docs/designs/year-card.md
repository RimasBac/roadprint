# Year Card

- Date: 2026-12-07. Status: **built** (board). Core, iOS and Android in one PR (ADR 0009).
- Full design and its three goldfish review rounds: kept by the board outside the repo.

## What it is

A free 9:16 picture a driver shares in December and January: "MY ROAD · 2026", the year's road network on the
night map, the year's tracked distance, trips and places, the most driven road with its sign, the year's highest
point, and the "Made with ROADPRINT" signature. It is RoadPrint's first marketing feature: drivers post it themselves.

## Decisions (board, 2026-12-07)

- **Only tracked trips count.** No driver-entered career or year number: the point of the app is to keep logging.
  The big number is labelled "Tracked in RoadPrint · since Nov 2026".
- **Free** for every driver, both platforms. It reverses plan §2.2/§3 ("no recap").
- **Season:** offered for year Y from Dec 1 of Y to Jan 31 of Y+1 (phone's time zone), every year.
- **Offered** only with at least 3 trips in the year (tracked or imported), in the busiest part of the world.
- **Never on the card:** speed, hours, distance per day or week, exact dates or times, home or yard, rankings, weather.
- **The map always shows the year's roads** (board, 2026-12-08: the Show map switch is gone); the note under the style
  picker says to check the company's social media rules.
- **Map or 3D:** 3D drapes the year's road network on the relief, like the Terrain card, and is Pro like it.
  It downloads the area's elevation once (`YearCardDisplay.terrainRequest`, ADR 0006).
- **Highest point** row only for a named pass (`NamedSummit`) or 1,000 m and higher.

## How it is built

| Part | Where |
|---|---|
| Rules and display values | `RoadPrintCore/.../Trip/YearCardDisplay.swift` (`targetYear`, `yearTrips`, `offeredYear`, `highestPoint`, `terrainRequest`, `make`); `HeatTripInfo.summit` |
| Android bridge | `AndroidCore.yearCard(unit:year:scene:timeZone:)` (year 0: this season; `scene` false: only `offered`), JNI `Core.yearCard`, `CoreRepo.yearCard`, contract `yearCard.2026` |
| iOS | `App/Share/YearCard.swift` (texts, card, sheet, Drive banner), row on My map, banner on Drive |
| Android | `share/YearCard.kt` (texts, card art, sheet, banner), row on My map, banner on Drive |
| Strings | `App/Localizable.xcstrings`, mapped in `android/strings/map.json` (section "Year card") |

Layout (360 × 640 pt): as the My map card, map insets top 140; title baseline 128 (Barlow 30); number 400;
label 423 (Inter semibold 11, tracking 1.5); trips line 440 (14); road row top 462.67; highest point 488.

## Open items

- The App Store link in the iOS share text waits for the app's App Store ID (`YearCardLinks.appStoreID`).
- Success measure: App Store Connect and Play Console downloads and sources, Dec 20 – Jan 10, against Dec 10–19.
