# RoadPrint iOS → Android PARITY SPEC (from code, 2026-11-30)

Read-only. Nothing was edited. Sources: every file under `App/` listed in the task, plus `RoadPrintCore` ProPolicy, TripDisplay, TripSummaryInfo, TripImporter, TripArchive, UserProfile and SyncService, plus `android/` to check the current state. Every English key in `App/Localizable.xcstrings` (233 keys) is the same as its English value, so the code literals below are the exact strings. Swift interpolation `\(x)` shows up in the catalog as `%@` or `%lld`. Apostrophes are copied as written: some strings use a straight `'`, others a curly `’`.

**Two conflicts to raise first:**
- AGENTS.md §7 (board, 2026-11-26) says "No Android work before the iOS App Store launch". The memory note about PR 129 / ROA-134 says the same.
- AGENTS.md §7 rule 9 says moving existing app-side logic (for example `TripFormatting`) into the core "waits until after the iOS launch". Every "MOVE TO CORE" item below is subject to that.

---

## 0. App shell

**Launch (`RoadPrintApp`, `RootView`)**
- `AppEnvironment.live()` sets up `tripStore` (a `SwitchableTripStore` over SwiftData plus CloudKit), `syncService` (CloudKit), `makeLocationSource` (CoreLocation), `profile: UserProfile` and `pro: ProStore`.
- The unit comes from AppSettings `RPDistanceUnit`. When it is empty, it falls back to `DistanceUnit.default(forRegionCode: locale.region)`.
- Root decides what to show:
  1. If `RPDidCompleteFirstLaunch` is false: **First launch**.
  2. Else if a `storageError` exists: **Storage unavailable**.
  3. Else: **MainTabView**.
- Global styling: text colour `text`, tint `accentText`, background `background` (full bleed).
- When the app goes to the background it flushes the store (`store.flush()`) and runs `syncService.didEnterBackground`. **PLATFORM.**

**Tabs (`MainTabView`)**

| Tab | Label | SF Symbol | Stack | Routes it handles |
|---|---|---|---|---|
| Drive | "Drive" | `steeringwheel` | NavigationStack(path: drivePath) | `AppRoute` |
| Map | "Map" | `map` | NavigationStack, no destinations | none |
| You | "You" | `person.crop.circle` | NavigationStack | `AppRoute` |

- Before `RecordingModel.bootstrap()` finishes, the screen is blank. After 300 ms it shows a ProgressView "Loading trips…" (body font).
- `AppRoute` has three cases:
  - `.trip(UUID)` opens TripDetailView (pushed).
  - `.allTrips` opens AllTripsView.
  - `.credits` opens CreditsView.
- When `openTripID` is set (after Recovery "End at the stop" or "End trip here"), the app switches to the Drive tab and sets the path to `[.trip(id)]`.
- When `summaryTripID` is set, TripDetailView(presentation: .summary) opens as a **fullScreenCover**. When it closes and `paywallAfterSummary` is true, the Paywall sheet opens with trigger `.tripEnded`.
- The Recovery sheet is presented over the tabs: medium detent, swipe-to-dismiss turned off.
- On every return to the foreground it calls `refreshTrips()`. It also listens to `syncService.changes()` and reloads, debounced by 750 ms.
- **The tab bar is hidden while recording** (set on HomeView).

**Settings stored (`AppSettings`, UserDefaults → Android DataStore, PLATFORM)**

| Key | Type | Meaning |
|---|---|---|
| `RPDistanceUnit` | String (`miles`/`kilometers`), empty = not chosen | Unit picker |
| `RPDidCompleteFirstLaunch` | Bool | Set by Continue on first launch |
| `RPICloudSync` | Bool; unset = on in release, off in DEBUG | iCloud sync toggle |
| `RPSeenPaywallAfterThirdTrip` | Bool, never reset (only a DEBUG store reset clears it) | 3rd-trip paywall shown once |

- Help URLs: privacy `https://rimasbac.github.io/roadprint/privacy.html`, support `https://rimasbac.github.io/roadprint/support.html`.
- The profile is not persisted. `startingCareerDistanceMeters` is always 0 in release, so the career lines only add up trips. It is only seeded in DEBUG screenshot mode.

---

## 1. First launch (`FirstLaunchView`)
- **Layout:** ScrollView, leading-aligned. Padding 20, top padding +32. Spacing 24 between blocks.
  1. BrandMark image, 50 pt wide, clipped to radius 14.
  2. "RoadPrint" in screenTitle.
  3. "Record your drives and build a map of the roads you’ve travelled." (body, textSecondary). Items 1–3 sit in a stack with spacing 12.
  4. A card (`rpCard`, padding 16):
     - section title "Before you drive" (cardTitle, uppercase, tracking 0.8, textSecondary)
     - "Start before rolling. End after parking. Never use your phone while driving." (body)
  5. "RoadPrint records your route only between Start Trip and End Trip. Your trips stay on this iPhone." (body, secondary)
  6. "Continue" primary button.
- No permission request here. Location is requested on the first Start Trip.
- **Android:** needs a variant string for "this iPhone". That is a board/Designer wording decision.

## 2. Storage unavailable (`StorageUnavailableView`)
- Centered stack, spacing 16, padding 20:
  - icon `externaldrive.badge.exclamationmark` at screenTitle size
  - "Storage unavailable" (screenTitle)
  - "RoadPrint can't save trips right now, so recording is turned off. Restart the app or free up space on your iPhone."
  - the error message (statLabel, secondary)

## 3. Drive tab (`HomeView` + `RecordingModel`)

**Layout:** ScrollView. Padding 20, bottom +8. Spacing 32 between the title and the state block. No navigation bar. Title "Drive" (screenTitle).

**Idle state** (spacing 24):
1. "Start Trip" primary button, disabled while busy.
2. One of two lines:
   - if location is blocked: "Location is off. Allow location in Settings to record a trip." (body, secondary)
   - otherwise: "GPS connects after you start." (statLabel, secondary)
3. If there are trips: "Last trip" (subtitle) and one **trip row card** (spacing 12). If there are none: "No trips yet. Tap Start Trip before you roll." (body, secondary).
4. "Career · \(distance)", where distance = `TripFormatting.distance(startingCareer + Σ row.distanceMeters)`, for example "Career · 1,234.5 mi". Body font, monospaced digits.
5. If there is more than one trip: "All trips" secondary button that pushes `.allTrips`.

**Recording state** (spacing 24; tab bar hidden):
1. "Recording · tap End when parked." (body)
2. Elapsed timer, live (`Text(timerInterval:)`, counts up, H:MM:SS). statNumber font, monospaced. Accessibility label "Elapsed time".
3. A status line (statLabel, secondary). On iOS it changes with permission, signal readiness or the warning deadline. Android checks the last fix on the visible timer tick.
   - if location is blocked: "Location is off. Your trip is still open. Enable location in Settings when parked."
   - else if there has been no recent fix for at least **15 s**: "Waiting for GPS. Recording will continue when a signal is available."
4. "End Trip" primary button, disabled while busy.

**Overlay while ending:** if ending takes more than 300 ms, a ProgressView "Finishing your trip…" appears (body, padding 24, card background, radius 20).

**Haptics:** medium impact on start and on end.

**Alerts**
- "Location is off for RoadPrint". Message "Allow location in Settings to record your next trip." Buttons "Open Settings" and "Not now" (cancel).
- "Precise location is off". Message "Turn on Precise Location for a more accurate route, or start with approximate location." Buttons "Open Settings" and "Start anyway".
- "Something went wrong". Message is the error text. Button "OK".

**Start flow**
- `locationAccess.request()`:
  - blocked or unknown: the location-off alert.
  - approximate: the precise-off alert.
  - precise: `TripRecorder.start()`, then begin capture.
- "Start anyway" refreshes the permission. If it is precise or approximate the trip starts; otherwise the location-off alert shows.

**Capture**
- `LocationFixPolicy(sessionStartedAt:)`. `gpsUnavailableSince` is cleared on a fix that is both accepted and recent.
- Every point goes through `recorder.record([point])`.
- iOS requests nearest-ten-metre accuracy, a 100 m distance filter and `automotiveNavigation`. Automatic pauses stay off and the blue indicator stays on during background recording. Android's location foreground service uses a 3 s minimum interval and a 100 m distance filter. Both apps keep capturing with the display off and stop sensor updates on End.

**End flow, in order**
1. Stop capture and drain the consumer.
2. `store.flush()`.
3. `recorder.end(at: now)`.
4. `TripProcessingService.process(trip)` (core `TripProcessor` with `PlaceIndex.bundled()` and `RoadIndex.bundled()`).
5. Reload the rows.
6. Paywall check: `ProPolicy.shouldShowPaywall(.tripEnded, completedTrips: rows.count, hasSeenAfterThirdTrip:, entitlement:)`. If true, set the flag and `paywallAfterSummary`.
7. `summaryTripID = trip.id`, which opens the full-screen summary.

**Bootstrap**
- `recorder.resumeIfNeeded()` resumes capture right away.
- `TripAnalyzer.unfinishedTripAction(points:now:)` decides the recovery case. For `forgotToEnd` it also needs `unfinishedStop(...)`.
- `processing.processPending()` retries unprocessed trips.
- `reload()` builds the rows: trips not in `.recording`, sorted by `startedAt ?? createdAt` descending. Each row uses `summary ?? analyzer.stats(trip)`, `TripFormatting.placesLine` and `mainRoad`.

**Trip row card (`TripListView`, used on Drive and in All trips)**
- An HStack inside a card (padding 16, radius 20, hairline border in the light theme). Spacing 12 between cards.
- Left column (spacing 4):
  - Date `.dateTime.year().month().day().hour().minute()`, for example "Nov 4, 2026 at 9:41 AM" (statLabel, secondary).
  - Stats on one HStack (spacing 16), or a VStack if they don't fit: distance `TripFormatting.distance` and duration `TripFormatting.duration`, both statNumber with monospaced digits.
  - Places line (statLabel, secondary), if any.
- Right side: RoadSign 30 pt tall, then chevron.right (statLabel, secondary).
- Tap pushes `.trip(id)`.

**Core used:** `TripRecorder`, `TripAnalyzer`, `LocationFixPolicy`, `TripStore`, `TripProcessor`, `PlaceIndex`, `RoadIndex`, `ProPolicy`.

**App-only logic**

| Piece | Tag |
|---|---|
| `TripFormatting.distance` (MeasurementFormatter, short unit, **exactly 1 decimal**: "649.0 mi", "1,044.7 km") | MOVE TO CORE (as a value plus unit symbol; the locale number format stays in the app) |
| `TripFormatting.duration` (whole minutes rounded down; "17m", "1h 5m"; abbreviated, leading zeros dropped) | MOVE TO CORE |
| `TripFormatting.placesLine` (regions, or countries if there are no regions, joined " · ") | MOVE TO CORE (differs from `TripPlaceSummary.names`, see §15) |
| Row building (sort, filter, stats fallback) | MOVE TO CORE (extend `TripRowDisplay` with `movingSeconds`, `mainRoad`, `placesLine`) |
| Career sum, 15 s waiting-for-GPS rule, busy/recording state, the end-flow sequence, the 3rd-trip paywall decision plus flag | MOVE TO CORE (a recording session state machine, §7.9). The flag storage is PLATFORM |
| Permissions, haptics, timers, background flush | PLATFORM |

## 4. Recovery sheet (`RecoverySheet`)
- **Presentation:** at launch over either tab. Medium detent, cannot be swiped away. Padding 24, spacing 24.
- **Layout:** title (screenTitle), message (body, secondary), a spacer, primary button, secondary button.
- **Forgot to end** (`.forgotToEnd(stop, stopStart, duration)`):
  - Title "Forgot to end?"
  - Message "This trip includes a \(TripFormatting.duration(duration)) stop. End it there?"
  - Primary "End at the stop": stop capture, flush, `recorder.endAtStop(stop)`, process, reload, then **push** the trip (not the summary).
  - Secondary "Keep recording": close the sheet; recording continues.
- **Interrupted** (`.interrupted(gapStart, gapEnd)`):
  - Title "Recording was interrupted"
  - Message "This trip was only partly recorded: iOS stopped the app while you were driving. Continue it, or end it here. The gap will be drawn dotted." The Android wording needs a change ("iOS").
  - Primary "Continue trip": close the sheet.
  - Secondary "End trip here": `recorder.end(at: last point timestamp)`, process, then push the trip. The trip is stored as `.partial`.
- No paywall check on these paths.

## 5. All trips (`AllTripsView`)
- Navigation title "All trips", inline. Padding 20. Spacing 24 between months.
- Empty: "No trips yet. Tap Start Trip before you roll."
- One group per month (`TripRowData.byMonth`, newest first):
  - header `month(.wide).year()` ("November 2026") in cardTitle style (uppercase, tracking 0.8, secondary)
  - trip row cards
- There is no free-tier lock on the list.
- `byMonth` → **MOVE TO CORE**.

## 6. Trip detail and Trip summary (`TripDetailView`)

**Two presentations**
- `.pushed`: from a list. Navigation title is the date `formatted(date: .abbreviated, time: .shortened)`. Toolbar menu "More" (`ellipsis.circle`) holds "Delete trip" (trash, destructive).
- `.summary`: full screen after End Trip. No navigation bar. Its own header:
  - "Trip complete" (screenTitle)
  - Subtitle: `weekday(.abbreviated).month(.abbreviated).day()`, plus `.year()` if the trip is not in the current year, then " · " and `TripPlaceSummary.headerNames(names)` joined " → ". Example: "Wed, Nov 4 · Utah → Nevada → California". Subtitle font, secondary, 1 line (3 lines at accessibility sizes), minimum scale 0.8.
  - Close button: xmark in a 32 pt circle filled `land`, inside a 44 pt touch area. Accessibility label "Close".
  - A swipe down on the header of more than 100 pt (mostly vertical) dismisses.
  - Success haptic once.
  - The "(+N)" career text and the career bar animate after 300 ms (RPMotion.spring: response 0.35, damping 0.85). No animation with Reduce Motion.

**States**
- Loading: after 300 ms, "Loading trip…".
- Missing:
  - pushed: "This trip is no longer on this iPhone."
  - summary: "We couldn't finish this trip. Your recording is saved." with "Try again" (primary, reloads) and "Done" (secondary).

**Layout of the loaded state**, top to bottom:
1. The summary header (summary only).
2. **Trip map** (`TripMapView`), edge to edge. Height clamp(0.47 × screen height, 300, 460) pt. Summary adds 12 pt top padding. Shown only when the route has a start area or any points.
3. A content stack: horizontal padding 20, top padding 16, spacing 24. Bottom padding of the whole view is 24.
   - Short-trip note, if there is a map but no route line: "This trip was too short to draw as a route. RoadPrint hides the start and end of every trip, so only the area is shown." (statLabel, secondary)
   - **Stats row.** An HStack (spacing 16). With a sign: the columns, a spacer, RoadSign 48 pt. Without a sign the columns share the width. If it doesn't fit: a VStack with columns at spacing 32 and the sign below.
     - Distance: `unit.displayValue(meters)` formatted with 0–1 decimals. Label "mile"/"miles" or "kilometer"/"kilometers" (singular when the value equals 1).
     - Moving time: `TripFormatting.clock` ("3:42"). Label "hours moving".
     - Places: `TripPlaceSummary.count`, only if above 0. Label from `TripPlaceSummary.noun`: "state"/"states", "province"/"provinces", "country"/"countries", "region"/"regions".
     - Each column is an `RPNumberStat`: value in statNumber over the label in statLabel secondary, spacing 2.
   - Places line (pushed only): `TripFormatting.placesLine` (subtitle, secondary).
   - Partial note, if status is `.partial`: "Partially recorded. Part of this trip is missing because recording was interrupted."
   - **Elevation chart**, if `ElevationProfile.make(route:unit:tripDistanceMeters:)` returns a profile. See §6a.
   - **Career block** (spacing 8):
     - Left: "Career: " (secondary) + "\(total) \(mi|km)" (bold, text) + " (+\(added))" (accentText, fades in). The numbers are `Int(unit.displayValue(...))` with grouping.
     - Right: "Million reached", or "\(remaining) to go" (secondary).
     - Font: subtitle.
     - Bar below, 6 pt tall: track is a `border` capsule, fill is a `route` capsule of width max(6, w × fraction), where fraction is `CareerProgress.beforeFraction` then animates to `afterFraction`.
4. **Pinned bottom bar.** Shown if this is the summary or the trip has a route.
   - "Share trip card" primary, only if the route is not nil. Opens ShareCardSheet.
   - "Done" secondary, 120 pt wide, summary only.
   - Horizontal layout; vertical at accessibility3 or larger.
   - Padding: horizontal 20, top 16, bottom 8. Background `background`, hairline `border` line on top.

**Delete alert**
- "Delete this trip?" Message "It will be removed from this iPhone. This can't be undone." Buttons "Delete" (destructive; deletes, then dismisses) and "Cancel".

**Load logic (app)**
- Trip from the store. Stats = `summary ?? TripAnalyzer().stats`.
- Area names: `AreaNamer.bundled().name(for: ApproximateArea)`, then the label "\(name) area". If start == end, only the start label is used.
- Map input: `MapSceneInput(trip:startLabel:endLabel:)`.
- Career: sum of every other non-recording trip, then `CareerProgress(otherTripsMeters:thisTripMeters:startingMeters:unit:)`.
- The share sheet gets `careerMeters = career.afterMeters` only if `startingCareerDistanceMeters > 0`. In practice that means never in release.

**Trip map (`TripMapView` + `MapSceneRenderer`)**
- Static: no pan, zoom or tap. Background `background`.
- `MapSceneBuilder.build(input, PlaceIndex.bundled(), size)` runs off the main thread. A spinner shows after 300 ms.
- Once rendered, the result is cached as an image.
- Type sizes are clamped at XXL.
- An `animateDraw` option exists (route draws in 0.9 s ease-out, then details fade in over 0.25 s), but **it is never turned on** in the current code.
- Draw order comes from `scene.drawOrder`:

| Layer | Drawing |
|---|---|
| Land | Even-odd fill in `land` |
| Region borders | Hairline (1/displayScale) in `border` |
| Country borders | 1 pt in `border` |
| Route glow (dark theme only) | Blur 6, opacity 0.45, width 9, `route` |
| Gaps | Dotted: 2 pt, dash [0.01, 6], round caps, `textSecondary` |
| Route | Light theme only: a `routeEdge` underlay of width 3 + 2.2. Then the `route` line at 3 pt, round caps and joins |
| Area circles | Radius from the scene. Fill `route` at 0.14 (dark) or 0.16 (light). Dashed stroke 1.5 pt, dash [3,3], in `route` (dark) or `routeEdge` (light). Centre dot r 3.5 in `route`, ringed with 3 pt of `background` |
| Summit | Triangle 10 × 8.5 filled `text`, 2 pt outline in `background` (dark) or `land` (light) |
| Labels | Region labels: Inter-SemiBold 13 (fixed size), tracking 2.5, uppercase, textSecondary at 0.35. Area labels: Inter-Medium 12 (mapLabel), textSecondary. Summit label at `labelBounds`: name in mapLabel semibold `text` (`NamedSummit.name(at:)` or "Highest point"), then the altitude 2 pt below in mapLabel, secondary |

- Accessibility strings: "Route map", "Route map.", "\(a) to \(b), through \(list).", "Through \(list).", "Highest point \(alt)."
- `TripMapView.altitudeText`: round to whole metres, convert to feet for miles. MeasurementFormatter, medium style, 0 decimals ("7,228 ft", "2,203 m"). → **MOVE TO CORE**.

**Core used:** `TripStore`, `TripAnalyzer`, `MapSceneInput`, `MapSceneBuilder`, `PlaceIndex`, `AreaNamer`, `CareerProgress`, `TripPlaceSummary`, `ElevationProfile`, `NamedSummit`. `TripDisplay.detail` already covers part of this for Android.

**App-only:** the subtitle composition, the plural label choice, career display ints, `hasRouteLine`, the "others" sum and the area label → MOVE TO CORE. Map drawing → PLATFORM (port of `MapSceneRenderer`).

### 6a. Elevation chart (`ElevationChartView`)
- A card: padding 16, spacing 12.
- **Header row:** `RPSectionTitle` "Elevation". On the right (or below the title if it doesn't fit):
  - At rest: "Highest point · \(altitude) · mile \(d)" or "Highest point · \(altitude) · km \(d)" (axis font, secondary).
  - While the finger is on the chart: "\(d unit) · \(alt unit)", for example "123 mi · 7,228 ft" (axis font, monospaced, `text`).
  - Altitude rule: round to whole metres, then convert. Numbers have 0 decimals and use the locale's grouping.
- **Plot:** 140 pt tall (180 pt from XXL up), 16 pt top padding.
  - Area fill: gradient from `route` at the theme's elevationFillOpacity (dark 0.5, light 0.34) down to 0, from the baseline (the lowest y tick) to the line.
  - Line: `route`, 2 pt, round caps and joins. One series per segment.
  - Summit: a 4 pt dot in `route` with a 1.5 pt ring in `card`.
  - Scrubbing: a hairline rule in `text` at 0.5 opacity, a dot at the nearest sample, a selection haptic for every whole unit crossed.
  - Only horizontal grid lines, from the y ticks, in `border`. Y labels on the leading side. At accessibility sizes only the first and last y tick are shown.
  - X tick labels: the first is anchored top-leading, the last top-trailing, the rest top-centre.
  - The plot is masked at the bottom only.
- **Tick text** (`tickText`): 0–1 decimals. Thousands ticks show "8k". The last tick of each axis adds the unit ("8k ft", "200 mi"). → **MOVE TO CORE**.
- Domains: x 0…totalDistance, y baseline…max(yMax, baseline + 1). The data (`ElevationProfile.series/summit/xTicks/yTicks/yMax`) is already in core.

## 7. My map tab (`MyMapView` / `MyMapScreen`)

**Data:** every stored trip → `HeatTrip` (nil while recording or unprocessed). Reloads whenever the rows change.

**Window:** `ProPolicy.filterHeatTrips(stored, datedBy: \.date, entitlement:, now:)`. Free = the rolling last 30 × 24 h. This window is applied before areas, totals and heat.

**Layout:** ScrollView, padding 20, bottom +8, spacing 16, no navigation bar.

1. **Header.**
   - "My map" (screenTitle).
   - Subtitle (subtitle font, secondary):
     - no trips: "Every road you drive, on one map."
     - filters active: the active filter parts joined " · " (place name, road, year if All time), with "Last 30 days" appended if the period is last 30 days
     - otherwise "Your last 30 days of trips", or "Every recorded trip since \(MMM yyyy)" (for example "Jan 2025")
   - Right side, if any trip is shown: a share icon button. 44 pt circle, `card` fill, 1 pt `border` ring, `square.and.arrow.up` in accentText at subtitle-semibold size. Accessibility "Share my map".
2. **States:**
   - Loading: nothing.
   - Empty: "Your map fills in as you drive. Every trip you record is drawn here, and the roads you drive most glow brightest."
   - Free with only older trips: "No trips in the last 30 days. Your older trips are safe. Pro shows every trip on your map." plus a "See Pro" secondary button (paywall `.tappedAllTime`).
3. **Area picker**, only if trips fall in more than one `WorldArea`. Segmented "Part of the world": "North America", "South America", "Europe", "Africa", "Asia", "Oceania", busiest first. Changing it clears the place and road filters.
4. **Period picker.** Segmented "Period": "Last 30 days" / "All time". Free users see "All time" with a lock.fill icon, and tapping it opens the paywall (`.tappedAllTime`) instead of switching. Default: Pro all time, free last 30 days.
   - On an entitlement change: free resets to `MapFilter(area, .last30Days)`; becoming Pro resets to `MapFilter(area)`, which is all time.
5. **Filter chips**, a horizontal scroll with spacing 8:
   - Year chip ("All years" or "2025"), shown if the period is all time **or** the user is free.
   - Place chip ("All places" or the name), if there are places.
   - Road chip ("All roads" or "I-80"), if there are roads.
   - Chip look: text + icon (chevron.down for Pro, lock.fill for free). Body font. Active chip text and border in `accentText`, otherwise `text` and `border`. Padding 12 × 8, `card` capsule, min height 44.
   - Pro: the chip opens a menu Picker ("Year"/"Place"/"Road"). Free: tapping opens the paywall `.tappedFilter`.
6. **No match:** "No trips match." with a "Clear filters" secondary button if `isNarrowed` (it clears year, place and road). Vertical padding 24.
7. **Heat map** (`HeatMapView`): edge to edge (−20 horizontal). Aspect from `MyMapLogic.aspect`: width/height clamped to 1.0–1.55, default 1.15. Insets 22/18/22/18. States: a spinner, or "These trips are too short to draw as routes." Accessibility "Map of your trips".
8. **Legend:** "Times driven" (statLabel, secondary), then "1×", a 6 pt capsule with a gradient across the palette, and "\(max(maxCount, 8))×" (axis font, secondary).
9. **Stats row**, equal columns: value in statNumber over the label in statLabel secondary, 1 line, minimum scale 0.6.
   - Distance: `MyMapLogic.totalDistance` gives the full number below 10,000, compact above ("60.3K", "725K", 3 significant digits), and unit word "miles" or "km".
   - Places: count plus noun from `ShareCardText.placeCount` ("states", "provinces", "regions", "countries"; singular forms for 1).
   - Trips: count plus "trip" or "trips".
   - Top road, if maxCount > 1: "\(maxCount)×" over "top road".
10. **Top roads** (`RPSectionTitle` "Top roads"; a card with 1 pt dividers inset 16). Top 5 from `MyMapLogic.topRoads` over the trips matching every filter except road.
    - Row: RoadSign 32 pt in a 44 pt frame, name (body semibold), distance "\(value) \(unit)" (statLabel, secondary), and "\(n)×" in statNumber (accentText when chosen).
    - The chosen row has an `accentText` 0.08 background.
    - Tap toggles the road filter for Pro; opens the paywall `.tappedFilter` for free.
11. **"Share my map"** primary button, which opens MyMapShareSheet.

**Heat drawing (`HeatMapArt`)**
- Base: `MapSceneRenderer` with land fill, country borders and labels. Region borders are added only if there are 300 or fewer region outlines.
- Palette (follows the theme): heat2, heat3, heat4, heat5. Linear interpolation between neighbouring colours.
- Width = 1.5 + 2.3 × heat.
- Lines are bucketed into `HeatMap.levels` (12) levels, with corners smoothed by quadratic curves through midpoints.
- Dark theme (glow):
  1. a layer with blur 7, opacity 0.34, stroke color(h × 0.5), width w + 7
  2. a layer with blur 2.2, opacity 0.6, width w + 2.2
  3. the main stroke
  4. for heat above 0.55, a pale core in the hottest colour at opacity (h − 0.55)/0.45 × 0.9, width w × 0.4
- Light theme: an underlay in the hottest colour at 0.3, width w + 1.6, then the main stroke.
- Layout: `HeatMap.make(routes:)`, then `MapSceneBuilder.buildHeat(heat, places:, size:, insets:, labels:)`, off the main thread.

**App-only logic: all MOVE TO CORE**
- `WorldArea` (+ `of(lat, lon)` boxes)
- `HeatTrip` (+ init from `Trip`)
- `MapFilter` (+ `isNarrowed`)
- `MyMapLogic`: `areas`, `shownArea`, `inArea`, `filtered`, `years`, `places`, `topRoads`, `roads`, `placeCount`, `aspect`, `totalDistance`, `legendMax`, `tripsLine`, `tripCount`
- the subtitle rules
- the filter reset on an entitlement change
- `HeatMapArt.color`, `width` and level bucketing (the numbers)

The Canvas drawing itself is PLATFORM.

### 7a. Share my map (`MyMapShareSheet` + `MyMapCard`)
- **Sheet:** NavigationStack titled "Share my map" with a "Done" button on the leading side. A card preview scaled to fit, radius 20, hairline border. "Share" primary button (ShareLink of a PNG image, preview title "RoadPrint map"). A spinner until the export is ready.
- **Card** (360 × 640 pt, exported at 3× = 1080 × 1920; always Night palette):

| Element | Spec |
|---|---|
| Map | Height 366.67, insets (91.3, 2, 64.7, 2) |
| Heat lines | Night palette, glow, softHalo 4. Base without labels |
| Region labels | Only regions the trips crossed (opacity 0.42) and their neighbours, meaning bounding boxes intersect after −2 inset (opacity 0.22). Inter SemiBold 12.67, tracking 3, uppercase, Night.textSecondary |
| Fades | Top 100, bottom 80 |
| Kicker | "My map", Inter Bold 9, tracking 3.7, uppercase, accent, at (24, 80) |
| Number | Barlow 84, tracking −0.5, baseline 413.33, x 22. Unit Barlow 24, uppercase, tracking 1, accent |
| Trips line | Inter SemiBold 14, baseline 436.67: "198 trips · 38 states" |
| Caption | Inter Medium 10.5, Night.textSecondary, baseline 453.33 |
| Top road | At top 462.67: RoadSign 21.33 (detail height 64) + "Most driven: \(name) · \(n trips)" in Inter Medium 10, secondary |
| Signature | See §9 |

- `MyMapCardContent.make`, `topRoadLine` and the neighbour label selection → **MOVE TO CORE**.

## 8. You tab (`YouView`)

**Layout:** ScrollView, padding 20, bottom +8, spacing 24, no navigation bar.
- Each section is an `RPSectionTitle` (horizontal padding 4) above a card. Spacing 8.
- A row is: label (body) + spacer + trailing content. Padding 16 × 8, min height 44.
- Dividers are 1 pt `border`, inset 16 on the leading side.
- A trailing value is body text in textSecondary. The chevron is `chevron.right` in statLabel, secondary.

Top to bottom:
1. "You" (screenTitle).
2. **Sync banner**, if `SyncStatus.banner`. Card, padding 16:
   - `.iCloudUnavailable`: "iCloud is not available" (body semibold), "Sign in to iCloud to back up your trips. They stay on this phone until then.", "Open Settings" link button.
   - `.storageFull`: "iCloud storage is full", "Your trips are safe on this phone."
3. **Career card** (padding 16):
   - "Career distance" (statLabel, secondary) over `TripFormatting.distance(career)` (statNumber).
   - Then `RPStat` "Trips" (count) and `RPStat` "Time driving" (`TripFormatting.duration` of total moving time). HStack with spacing 32, or a VStack.
4. **"Trips"** section: "All trips" row, value = count, chevron. Pushes `.allTrips`.
5. **"RoadPrint Pro"** section:
   - "Status": "Pro" or "Free".
   - "Get Pro" + chevron, free only. Opens the paywall `.tappedAllTime`.
   - "Restore purchases" + chevron (a spinner while working). Afterwards an error or info line (statLabel, secondary), for example "No purchases to restore on this Apple Account."
   - "Manage subscription": opens `https://apps.apple.com/account/subscriptions`.
6. **"Your data"** section (all of it disabled while busy):
   - "Export all trips": disabled and at opacity 0.4 when there are no trips.
   - "Import trips": opens the file picker.
7. **"Settings"** section:
   - "Units": menu picker "Miles" / "Kilometres". It writes `RPDistanceUnit`.
   - "iCloud sync": toggle. Turning it on is immediate. Turning it off asks first: "Turn off iCloud sync?" / "Trips will stay only on this phone." / "Turn off" (destructive) / "Cancel". `syncService.setEnabled` rebuilds the store.
   - "Location access": value "On", "Approximate", "Off" or "Not asked yet". Tap opens the system Settings.
8. **"About and privacy"** section:
   - "Privacy policy" and "Support": open in an in-app browser (SFSafariViewController; Android Custom Tabs).
   - "Delete all data": accentText colour. Disabled while recording, busy or transferring.
   - "Version": "1.0 (42)" (version, plus the build number in brackets when there is one).
   - "Credits": pushes `.credits`.
   - Footer text inside the card: "Start before rolling. End after parking. Never use your phone while driving." (body, secondary, padding 16).

**Delete all data (one step only)**
- Alert "Delete all data?". Message "All trips will be deleted from this iPhone. This can’t be undone." Buttons "Delete all data" (destructive) and "Cancel".
- Action: `model.deleteAllTrips()` (deletes every trip one by one, then reloads), then `TerrainTileStore.shared.purge()`.
- On failure: "Something went wrong" / "RoadPrint couldn’t delete all trips. Try again." / "OK".
- It does **not** reset settings, the first-launch flag or the paywall flag.

**Credits (`CreditsView`)**
- Navigation title "Credits", inline. Padding 20, spacing 24. Each block is an `RPSectionTitle` + body text.
- "Map data": "Made with Natural Earth. Free vector and raster map data at naturalearthdata.com. Natural Earth I land cover raster for the Terrain card."
- "Elevation": the long AWS Terrain Tiles attribution paragraph. Copy it verbatim from `App/Home/YouView.swift` line 416: it lists Mapzen/AWS, ArcticDEM, Australia, Austria, Canada, EU-DEM, ETOPO1, INEGI, LINZ, Kartverket, the UK Environment Agency, and USGS 3DEP/GMTED2010/SRTM.
- "Photos": "The Print card's sample backdrops: the night sky over Moab and Highway 191 by Arches National Park (US National Park Service, public domain) and a bright cloud sky by Trixia Lao (CC0)."
- "Fonts": "Inter by the Inter Project Authors and Barlow Condensed by Jeremy Tribby, under the SIL Open Font License 1.1."

## 9. Share trip card sheet (`ShareCardSheet`, `ShareStylePicker`)

**Shell:** NavigationStack titled "Share trip card" (inline), "Done" on the leading side. VStack with spacing 12, horizontal padding 20, bottom 12, top 8:
1. preview
2. style strip
3. option row (min height 34)
4. action button(s)

**Preview:** a swipeable pager over all four styles (`TabView` page style, no dots), synced with the strip. Each page is the 360 × 640 card scaled to fit, radius 20, hairline border. While a page isn't ready it shows the bundled thumbnail (blur 6, opacity 0.6) on Night.background with a spinner.

**Style strip:** four thumbnails, 60 × 106.67 pt, radius 8.
- Selected: ring in Night.route, 2.5 pt wide, sitting 3.5 pt outside the thumbnail. Others: 1 pt Night.border.
- A PRO badge sits top-right on a locked style.
- Name below: Inter 10.5, bold and accent when selected, medium and secondary otherwise.
- Selection haptic. Accessibility "\(name), Pro" when locked.
- Thumbnails: `App/Resources/ShareStyles/{nightHighway,roadAtlas,print,terrain}.jpg` and `terrain-sample.jpg`.

**PRO badge:** "PRO", Inter 7.5 (weight `.heavy`, which falls back to Inter-Regular; see §15), tracking 0.6, Night.background on a Night.route capsule, height 13, horizontal padding 4.5.

**Styles** (`ShareCardStyle`): "Night Highway", "Road Atlas", "Print", "Terrain". Only Terrain is locked for free users (`ProPolicy.isAllowed(.terrainCard)`).

**Option row by style**
- Night Highway / Road Atlas: segmented "Format" picker "Picture" / "Video". For free users "Video" reads "Video · Pro". Choosing it while locked switches back to Picture and opens the paywall `.tappedVideo`. If the user buys Pro from that paywall, the format switches to Video. Switching to a non-map style forces Picture.
- Print: backdrop chips "Night sky", "Bright sky", "Your photo" (opens the photo picker), "Clear". Chips are Inter SemiBold 13, height 32; selected = Night.route fill with Night.background text; otherwise `card` fill with a `border` ring.
- Terrain: a note (statLabel, secondary):
  - locked: "The preview shows a sample trip."
  - otherwise: "3D relief · downloads elevation once per area"

**Actions**

| Style / state | Action |
|---|---|
| Map card, Picture | "Share" primary: ShareLink of the PNG image (preview "RoadPrint trip card"); a spinner until ready |
| Map card, Video | While rendering: a progress bar (accent) and "Making your video…". When ready: "Share" (MP4 `RoadPrint-trip-<style>.mp4`, preview "RoadPrint trip video"). On failure: "The video couldn't be made. Share the picture instead." |
| Print | "Details" secondary menu with toggles: "Elevation" (only if the route has altitude) and each stat label with its first letter capitalised. Next to it, "Share" (or "Share sticker" when Clear): a PNG `RoadPrint-print-<backdrop>.png`, opaque unless Clear |
| Terrain, locked | "Unlock Terrain with Pro" (paywall `.tappedTerrain`; after buying, it retries) |
| Terrain, loading | A disabled "Share" |
| Terrain, ready | "Share" (image) |
| Terrain, offline or failed | Message plus "Try again". Offline: "Terrain will be ready when you're back online. The other cards work offline." Failed: "The Terrain card couldn't be drawn for this trip. Share another card instead." |

**Terrain placeholder** (`TerrainPlaceholder`)
- The terrain sample image: blur 14 and opacity 0.7 while loading; no blur and opacity 0.55 when locked. Under a Night.background tint of 0.35 (0.25 when locked). A plate at 0.86 opacity, radius 20.
- Loading: "Drawing the land…" (Inter Bold 17), "Elevation for this trip’s area" (Inter 12, secondary), a progress bar 150 pt wide in Night.route.
- Locked: the PRO badge at ×1.6, "Terrain is part of Pro", "Your run across the land in 3D".
- Offline: the `wifi.slash` icon.

**Data rule:** every card is built only from `TripShareSummary.make(from: trip, options: ShareOptions(includeRoute: true))` (§7b.3).

### 9a. Map cards (`ShareCard`)
- Card size 360 × 640 pt, exported at ×3. Margin 24.
- Story-safe area: all text between 73.3 and 533.3 pt.
- `shift` = 52 for Night Highway and 40 for Road Atlas when the trip has no elevation.

**Map spec (`ShareCardMetrics.map`)**
- Night Highway, Print, Terrain: top 0, height 333.33 + shift, insets (94.7, 21.3, 84.6, 21.3).
- Road Atlas: top 133.33, height 260 + shift, insets (30, 21, 30, 21).
- Card label rules `cardLabels`:
  - summitWidth 84, summitHeight 20, summitGap 8.7, summitRise 4
  - summitOffsets [0, 3, 6, 9, 12, 16, 20, 24, −20, −24], summitRouteClearance 3
  - regionBand (fadeTop + 13)…(h − fadeBottom + 20), Night only
  - regionRouteClearance 31.7, regionSpacing 39

**Content (`ShareCardText.content`)**
- distance: ("649", "miles"/"km"), 0–1 decimals
- subtitle: "Utah → California · Nov 4" (UTC date)
- title: first → last region, or countries if there are 2 or more
- longDate: "Wednesday, November 4, 2026"
- chips: [duration], then "N states" if there are 2 or more places, then the altitude if fewer than 2 chips or there is no summit marker
- stats: [distance/unit, clock/"hours", count/noun, alt/"\(sym) summit"]
- crossed codes, the summit name (`NamedSummit`), "Highest point" when there is none

**Night Highway** (dark)
- Background Night.background.
- Map canvas with a top fade (100) and bottom fade (80) to the background.
- Map art, in order:
  1. land, region and country borders
  2. gaps, only when finished
  3. halos: width 30 / blur 15 / opacity 0.16; 13 / 7 / 0.38; 7 / 2.5 / 0.7
  4. core 3.3 pt Night.route
  5. a centre line 1 pt in Night.heat5 at 0.85
  6. while drawing, a headlight: blurred (5.33) circle r 13.33 in heat5 at 0.45, plus a white dot r 2.33
- Big number: Barlow 100, tracking −0.67, baseline 383.33 + shift, x = 21. Unit: Barlow 26, uppercase, tracking 1, Night.accentText. The unit stays in place while the number counts.
- Subtitle: Inter SemiBold 14, Night.text, baseline 407.33 + shift.
- At top 418 + shift: RoadSign 29.33 (detail 88), then chips in Inter Medium 11.5, padding 11.3, height 24, Night.land capsule, 0.67 Night.border.
- Elevation strip: top 456.67, 312 × 40, line Night.route 1.5, fill 0.45 → 0.12, summit dot Night.text r 2.5. Under it, from 496.67 to the bottom edge, an amber gradient 0.12 → 0 whose width grows with the video progress.
- Signature at centre y 516.67.

**Road Atlas** (light)
- Background Day.background.
- Title: Barlow 30, uppercase, baseline 100, max width shrinks by 60 when there is a sign.
- longDate: Inter 11.5, Day.textSecondary, baseline 118.67.
- Sign: height 40 (detail 120), right-aligned at top 75.33.
- Map at y 133.33 with 0.67 Day.border rules top and bottom. Route: Day.routeEdge 4.0 under Day.route 3.33. Headlight: blur 4, r 9, route at 0.45, plus a dot in routeEdge.
- Rule: 1 pt Day.text at 404 + shift.
- Stat values: Barlow 26, baseline 437.33 + shift, in 4 equal columns.
- Stat labels: Inter SemiBold 7.5, tracking 1.5, uppercase, baseline 450.67 + shift.
- Strip: top 464, height 36.67, Day.route, fill 0.4 → 0, no dot.

**Marks on both cards**
- Start and end rings: r 10, fill route at 0.13, dashed 1 pt [1.67, 2.33], a ground-coloured dot r 3 with a route dot r 2.
- Summit triangle: 8.67 × 7.33, growing from 0.6× to full size.
- Area labels: Inter SemiBold 7.33, tracking 0.83, uppercase. Opacity 0.85 (night) / 0.75 (paper). Placed on the side the route doesn't leave from: baseline −16.7 or +24, aligned to the ring edge, clamped inside the margins.
- Summit label: name Inter Bold 9.33; altitude Inter Medium 8.
- Region codes: Inter SemiBold 12.67, tracking 3, uppercase. Crossed 0.42 / others 0.22 (night); 0.5 / 0.28 (paper). Skipped when they collide with other labels (6 pt padding).

**Signature (`ShareCardSignature`):** height 22. BrandMark 18.67 pt, radius 4.3, a 0.5 pt caption ring at 0.35. Then "Made with" (Inter SemiBold 6, tracking 1.5, uppercase) above "ROADPRINT" (Inter Bold 10, tracking 3). Spacing 7.

### 9b. Video (`CardVideo`, `CardMotion`)

| Setting | Value |
|---|---|
| Frame rate | 30 fps |
| Hold (empty map) | 0.2 s |
| Draw | 2.8 s, ease-out cubic (1 − (1 − t)³) |
| End hold | 2.0 s |
| Total | 5 s, 150 frames |
| Fades | The summit and the end fade in over 0.25 s once the route tip passes them |
| Number | Counts up in whole units |
| Elevation strip | Clipped to progress, with a front dot |
| Gaps | Drawn only when finished |
| Encoding | H.264 High (auto level), 10 Mbps, 1080 × 1920, even sizes. Identical still frames are drawn once |
| Preview | Loops live |

- `Timing` (`progress`, `time(atProgress)` = hold + draw·(1 − ∛(1 − p)), `stillKey`), `CardMotion.appear`, `ShareCardArt.trimmed` and `fraction` → **MOVE TO CORE**.
- Encoder → **PLATFORM** (MediaCodec / Media3).

### 9c. Print card (`PrintCardView`, `PrintCardContent`)
- **Layout is in core:** `PrintCard.layout(input, ink:, mode: .full, arrangement: PrintArrangement(hidden:), measurer:)`. It is computed for both inks.
- **Ink by backdrop:**
  - night sky or Clear: light
  - bright sky: dark
  - your photo: `PrintInkChooser`, mean relative luminance of the lower two-thirds of a 9 × 16 aspect-fill sample, threshold 0.35
- **The app draws, in order:**
  1. The shadow (light ink) or halo (dark ink) via `PrintCard.shadow(for:)`: a wide pass, then the tight pass drawn twice.
  2. The route glow (`CardTokens.Print.Route.Glow`).
  3. The elevation fill as a gradient.
  4. The art shapes: text, stroke, fillCircle, strokeCircle, dot, arrow, sign.
- Colours come from `PrintCard.color(paint, ink)` as hex.
- **Input (`PrintCardContent.input`):**
  - from/to: `title` logic, falling back to the area labels
  - date: "Wednesday, November 4" (UTC)
  - wordmark "RoadPrint"
  - stats: "Moving time" + duration; place count + noun; then either "Career miles" / "Career km" (only if `careerMeters` is set) or "Highest point" + altitude (if the route has altitude)
  - `elevationKicker` "Elevation"; `summitLabel` "Highest point · \(alt)"
  - distance unit uppercased
  - `signAspect` from `RoadSign.width`
- `PrintCardContent`, `PrintInkChooser.luminance` (pure on RGB bytes), `PrintBackdrop.ink` → **MOVE TO CORE**. `CoreTextMeasurer` → **PLATFORM** (an Android `Paint` implementation of `CardTextMeasuring`, using the same PostScript-weight mapping: below 450 Regular, below 550 Medium, below 650 SemiBold, otherwise Bold).
- Backdrop images: `App/Resources/ShareBackdrops/night-sky.jpg` and `bright-sky.jpg`. Clear shows a 10 pt checkerboard of Night.background and Night.border in the preview only.

### 9d. Terrain card (Pro; `TerrainCardView`, `TerrainTiles`)
- **Pipeline:**
  1. `TerrainRequest(mode: .route if the route has altitude, otherwise .flat)`
  2. `TerrainCard.plan`
  3. fetch the tiles
  4. `TerrainCard.render(request, plan, tiles, landCover)`
  5. `TerrainCard.summitLabel(...)`, route mode only
  - Progress is reported as 0–0.8 during the download.
- **Content:**
  - date: long, with year
  - title: one line "A → B" if it fits the width (measured), otherwise two lines "A" and "→ B"
  - number and unit
  - chips: duration; "N states" if there are 2 or more; "Elevation unavailable" when flat
  - kicker "Highest recorded point"; summit value and name
- **Drawing (`TerrainCardArt`):**
  1. the relief image
  2. top and bottom scrims
  3. the ribbon: hidden runs dashed, gap links dotted, a blurred ground shadow, then the lifted glow passes, the casing and the line, then the endpoint circles
  4. inside one text-shadow layer: place markers, the summit leader + marker + 2–3 lines, the type (kicker, title, number + unit, sign, chips)
  - All values come from `CardTokens.Terrain`.
- `TerrainCardArt.runs` and the content → **MOVE TO CORE**.
- **Network (PLATFORM):**
  - Base URL `https://s3.amazonaws.com/elevation-tiles-prod/terrarium`, path `/{z}/{x}/{y}.png`.
  - Ephemeral session: no cookies, no URL cache, request timeout 20 s, resource timeout 90 s, 6 concurrent requests. A non-200 response or any error counts as offline.
  - Cache folder `Caches/TerrainTiles/{z}-{x}-{y}.png`, 200 MB, pruned least-recently-used by modification time (the time is updated on read). Purged by Delete all data.
  - PNG decoding must return the **raw bytes with no colour management**: a Terrarium pixel is a number, not a colour.
  - Land cover: `App/Resources/Terrain/landcover-4min.png` (5400 × 2700, about 44 MB as RGB). Load it per render.
- This is the **only** network use besides the store, purchases and help pages (ADR 0006).

## 10. Paywall (`PaywallSheet`)
- **Presentation:** a sheet, **always night** (`preferredColorScheme(.dark)`). ScrollView, horizontal padding 20, bottom 24, spacing 16.
- **Close button:** top-right, 44 pt circle with an ultraThinMaterial background, xmark. Accessibility "Close".
- **Layout:**
  1. **Art**, 240 pt tall, edge to edge: a HeatMapView of the stored trips (the caller's trips when opened from My map). With no trips: `card` fill with the `map.fill` icon in accent.
  2. "RoadPrint Pro" (screenTitle).
  3. "Every road you've driven, on one map." (subtitle, secondary)
  4. **Benefits** (spacing 8; icon 24 pt wide in accent; body text):
     - `map`: "Your map, all time. Free shows the last 30 days."
     - `line.3.horizontal.decrease.circle`: "Filter by year, place and road."
     - `play.rectangle`: "Share your run as a video that draws the route."
     - `mountain.2`: "The Terrain card: your run across the land in 3D."
  5. **Plans** (spacing 8), or the unavailable text:
     - Unavailable: "Pro isn't available right now. Check your connection and try again." when offers failed, else "Loading prices…".
     - Yearly row: "Yearly" + a "Best value" capsule (statLabel semibold, buttonPrimaryLabel text on a buttonPrimary capsule) + detail "7-day free trial" if the trial is available.
     - Monthly row: "Monthly".
     - Each row: radio icon (`largecircle.fill.circle` / `circle`), price "\(price) / year" or "/ month", padding 16, card radius 20, border 2 pt accent when selected, 1 pt border otherwise.
     - Yearly is preselected. If one plan is missing, the other is used.
  6. **Buy button:** "Start 7-day free trial" if the chosen plan has a trial, otherwise "Continue". A spinner while working.
     - Under it, centred statLabel secondary: "Free for 7 days, then \(price) per year. Cancel anytime." / "\(price) per year. Cancel anytime." / "\(price) per month. Cancel anytime."
  7. An error line if any (statLabel, secondary).
  8. **Footer:**
     - "Restore purchases" text button.
     - Legal text, Apple-specific: "Payment is charged to your Apple Account at confirmation of purchase. The subscription renews automatically unless it is cancelled at least 24 hours before the end of the current period. Your account is charged for renewal within 24 hours before the end of the period. Manage or cancel any time in your Apple Account settings. Any unused part of a free trial ends when you subscribe." Android needs a Google Play version.
     - Links "Terms of Use" (Apple standard EULA URL) and "Privacy Policy" (the privacy URL).
- It closes itself when the user becomes Pro. The trigger does not change the content.

**Pro gating (`ProPolicy`, core)**

| Feature | Rule |
|---|---|
| All-time map, map filters, video card, terrain card | Pro only (`isAllowed`) |
| My map window | `heatWindow` / `filterHeatTrips`: free = last 30 × 24 h |
| Paywall | `shouldShowPaywall`: never for Pro or with 0 completed trips. Tap triggers always show it. `.tripEnded` only when the count is exactly 3 and the flag is not set. Launch and import never trigger it |

| Trigger | Where it fires |
|---|---|
| `.tappedAllTime` | Period lock, "See Pro", "Get Pro" on You |
| `.tappedFilter` | Chips, Top roads |
| `.tappedVideo` | Video format |
| `.tappedTerrain` | "Unlock Terrain with Pro" |

**Purchases (PLATFORM)**
- `PurchaseService` protocol: `currentEntitlement`, `entitlementUpdates`, `offers`, `purchase` (returns nil when cancelled), `restore`.
- Product IDs `com.rimasbac.roadprint.pro.yearly` and `com.rimasbac.roadprint.pro.monthly`. Entitlement `pro`.
- RevenueCat: the current offering's annual and monthly packages. A free trial counts as eligible when the status is eligible or unknown.
- Fallback: StoreKit 2 directly.
- **Tester Pro:** Info.plist `RPTesterPro=YES` **and** a sandbox (TestFlight) receipt → Pro. Android needs a board decision (for example license testers or an internal track).
- DEBUG: `-RPEntitlement pro|free`, `-RPFakeStore` ($39.99 yearly with trial, $4.99 monthly).
- Manage-subscription URL and legal text need Play equivalents.
- Play products and RevenueCat Android are **board-only** setup (AGENTS §6).

## 11. Import and export (You → Your data)
- **Export:**
  - Only non-recording trips. With none: "There are no trips to export yet."
  - `TripArchive(exportedAt:, appVersion:, profile:, trips:).encoded()` for the JSON, and `GPXWriter.document(trips:)` for the GPX.
  - Files `RoadPrint-YYYY-MM-DD.json` and `.gpx` (`ExportFileNames`, UTC date) in a temporary `RoadPrintExport-<uuid>` folder.
  - Both files go to the system share sheet together. The temp folders are deleted when it closes.
- **Import:**
  - File picker for json, gpx (`com.topografix.gpx`) and xml.
  - `TripImporter.plan(data:fileName:existing:localProfile:)` returns an `ImportPlan`.
  - **Preview sheet** (medium/large detents; can't be dismissed while working):
    - "Import trips" (screenTitle)
    - a card: "\(found) trips found"; "\(alreadyHere) already here" (if above 0); "\(importCount) will be added" (if above 0); skipped lines:
      - "\(n) tracks have no times. To restore, choose the .json file"
      - "\(n) tracks are too short to import"
      - "\(n) unfinished trips skipped"
    - "Import" primary (disabled if there is nothing to add or while working)
    - "Cancel" (min height 44)
  - Apply: save `toInsert + toReplace`, `flush`, `deduplicate`. If `needsProcessing` (GPX), process each trip. Then refresh.
- **Alert** "Couldn't finish" + message + "OK":
  - export: "Your iPhone is out of space. Free some up and try again." / "RoadPrint could not write the export files. Try again."
  - read: "RoadPrint could not open that file."
  - core `ImportError.message`: "This file was made by a newer RoadPrint. Update the app to open it." / "This isn't a RoadPrint or GPX file." / "This file is damaged and can't be read." / "There are no trips in this file."
  - save: "RoadPrint could not save the imported trips. Nothing was lost. Try again."
  - The alert waits until the preview sheet has closed.
- The `TransferError` cases and messages, and the skip-line counts → **MOVE TO CORE** (as keys). File IO and pickers → **PLATFORM**.
- The Android facade already has `importFile`. It needs `export`, `applyPlan` and `deleteAll`.

## 12. Sync (iOS only today)
- CloudKit plus a local safety archive written on background. `SyncStatus` values: available, off, noAccount, quotaFull, error. Banners as in §8.
- Android has no equivalent. The You-tab "iCloud sync" row and the banners need a board decision. AGENTS §8 forbids network use without approval. Android Auto Backup is also worth deciding on.

---

## 13. Design system (identical look)

**Fonts**
- Bundled: Inter 400/500/600/700 and Barlow Condensed 600/700.
- App code uses Barlow Condensed **Bold** for every number: statNumber, card numbers, road-sign numbers, Road Atlas titles and stats. Card tokens may use SemiBold through `CardTokens`.
- Inter is used for all other text.
- `Font.rpText(weight:)` maps bold, semibold and medium to Inter-Bold, SemiBold and Medium. **Any other weight (for example `.heavy`) becomes Inter-Regular.**

**RPType** (sizes scale with Dynamic Type relative to the text style shown, except regionLabel)

| Style | Font | Size | Notes |
|---|---|---|---|
| axis | Inter-Regular | 11 | caption2 |
| body | Inter-Regular | 16 | |
| button | Inter-SemiBold | 17 | |
| cardTitle | Inter-SemiBold | 12 | tracking 0.8, UPPERCASE |
| mapLabel | Inter-Medium | 12 | |
| regionLabel | Inter-SemiBold | 13 | fixed size, tracking 2.5, UPPERCASE |
| screenTitle | Inter-Bold | 22 | |
| statLabel | Inter-Regular | 13 | |
| statNumber | BarlowCondensed-Bold | 34 | monospaced digits |
| subtitle | Inter-Regular | 15 | |

**Colours** (hex, dark / light; from `Design/tokens.json`; the Night and Day sets are fixed regardless of the phone theme)

| Token | Dark | Light |
|---|---|---|
| accentText | #FFB547 | #9C4E00 |
| background | #14161C | #F5F3EE |
| border | #30353F | #D3CDC0 |
| buttonPrimary | #FFB547 | #FFB547 |
| buttonPrimaryLabel | #16181D | #16181D |
| card | #1D2029 | #FFFFFF |
| land | #1D2029 | #E9E5DB |
| route | #FFB547 | #E8830A |
| routeEdge | #FFB547 | #9C4E00 |
| text | #F0EFEC | #16181D |
| textSecondary | #A6AAB4 | #5D6470 |
| heat1 | #8A4A12 | #F3C98B |
| heat2 | #C2650F | #E8A24A |
| heat3 | #F08C1A | #D97A12 |
| heat4 | #FFB547 | #B85C00 |
| heat5 | #FFE1A0 | #7A3A00 |

**Spacing, radius, size, stroke, opacity, motion**
- Space: xs 4, s 8, m 12, l 16, xl 24, xxl 32, screenMargin 20.
- Radius: button 14, card 20, chip capsule.
- Size: buttonHeight 50, minTouch 44, chartHeight 140 / 180, chartDot 4, gapDotSpacing 6, mapDotRadius 3.5, summit 10 × 8.5, areaDash 3, hairline 1/scale.
- Stroke: route 3, routeGlow 9 (blur 6), gap 2, areaCircle 1.5, mapDotRing 3, countryBorder 1, summitOutline 2, chartLine 2, chartDotRing 1.5.
- Opacity: disabled 0.4, regionLabel 0.35, routeGlow 0.45, scrubRule 0.5.
- Motion: fast 0.15, standard 0.25, slow 0.4, routeDraw 0.9 ease-out; spring response 0.35, damping 0.85.
- Theme draw values:

| Value | Dark | Light |
|---|---|---|
| areaFillOpacity | 0.14 | 0.16 |
| cardBorder | false | true |
| elevationFillOpacity | 0.5 | 0.34 |
| routeEdgeExtra | 2.2 | 2.2 |
| routeGlow | true | false |
| summitOutlineOnBackground | true | false |

**Components**
- **Buttons:**
  - Primary: buttonPrimary fill, buttonPrimaryLabel text.
  - Secondary: `card` fill with `text`, plus a hairline `border` in the light theme.
  - Both: full width, min height 50, radius 14, padding 16 × 8, font button 17.
  - Pressed: scale 0.97 and opacity 0.85, animated over 0.15 s. Disabled: opacity 0.4.
- **Card:** `card` fill, radius 20, hairline `border` in light only.
- **RPStat:** label above value, spacing 4.
- **RPNumberStat:** value above label, spacing 2.
- **RPSectionTitle:** the cardTitle style.

**Road signs (`RoadSign`)**
- Vector templates from `Design/road-signs/*.svg` (asset `RoadSign-<template>`; generated `RoadSignSpec` from `signs.json`). The viewBox is 64 tall.
- Choosing the template: network → `accept` regex, else `generic`. Variant rule. "wide" if the text is longer than `wideAbove`. "small" if the detail height is below `smallBelow`.
- Fitting the number: Barlow Condensed Bold at the template `fontSize`, plus tracking. If it is wider than the textBox, scale down; below `minScale`, fall back to generic at the minimum size. When scaled, the baseline is centred using capHeight 0.7.
- The number is drawn in `textColor` centred at `textBox.midX`. Signs keep their real colours in both themes. Accessibility label = `roadName` ("I-80", "US-50", or the ref).
- Sizes used: 30 (rows), 48 (detail), 32 (top roads), 29.33 / 40 / 21.33 (cards, with detail heights 88 / 120 / 64).
- **MOVE TO CORE:** template choice and fitting, given a measurer. **PLATFORM:** Android vector drawables plus Compose text.

---

## 14. Suggested Android implementation batches (each one shippable)

| # | Batch | Android UI work | Core additions (move from App/) |
|---|---|---|---|
| B0 | Shell and design parity | Three tabs (Drive/Map/You, Map hidden until B5), tab bar hidden while recording, both themes, fonts (Inter 400–700, Barlow 600/700), RPType, button/card/stat/section-title components, strings generated from xcstrings plus Android wording variants, DataStore for the 4 settings, first launch, storage-unavailable, 300 ms loading | `TripFormatting` (distance with 1 decimal, duration, clock) as values; a shared string-key enum for plurals (mile/miles, state/states…) |
| B1 | Drive and recording | Start/End, permission dialogs (precise vs approximate), timer, waiting-for-GPS after 15 s, "Finishing your trip…", error dialog, haptics, Last trip card with road sign, Career line, All trips by month, Recovery sheet (both cases) | A recording session state machine (isRecording/busy/waitingForGPS/finishing/recovery/end sequence/open-trip result); `TripRowDisplay` + `movingSeconds`, `mainRoad`, `placesLine`; `byMonth`; career sum; RoadSign template selection and fit (`CardTextMeasuring`); road-sign SVG → vector drawable generator |
| B2 | Trip detail and summary | Port `MapSceneRenderer` exactly; stats row, notes, places line, elevation chart with scrub, career block and animation, delete, the full-screen summary after End, "Share trip card" hidden until B4 | Extend `TripDetailDisplay`: subtitle parts, career display values (total/added/remaining/fractions), `hasRouteLine`, the "others" sum; `altitudeText` values; elevation tick text and summit text; area-label format |
| B3 | You and data | Career card, sections, Units, Location access, Privacy/Support (Custom Tabs), Version, Credits (verbatim), Delete all data (+ tile purge later), Export (JSON+GPX share intent), Import (picker, preview sheet, alerts). Sync row and banners left out pending the board | Facade `export(profile)`, `applyImport(plan)`, `deleteAll()`; `TransferError` + message keys; skip-line counts |
| B4 | Picture share cards | Share sheet (pager, strip, option row), Night Highway, Road Atlas, Print (backdrops, photo picker, Details menu, sticker), PNG export 1080 × 1920, share intent | `ShareCardText.content`, `ShareCardElevation.make`, `ShareCardMetrics` (constants and label rules), `ShareCardArt` geometry (`trimmed`, `fraction`, area-label placement, label collisions), `PrintCardContent.input`, `PrintInkChooser.luminance`, `PrintBackdrop.ink`; an Android `Paint` measurer |
| B5 | My map | Map tab, heat Canvas port (12 levels, glow passes), area/period/chips, legend, stats, Top roads, Share my map card. Entitlement stubbed to `free`, with a paywall that shows "Pro isn't available…" | `WorldArea`, `HeatTrip`, `MapFilter`, the whole of `MyMapLogic`, subtitle rules, filter reset on entitlement change, heat colour/width numbers, `MyMapCardContent`, neighbour-label selection |
| B6 | Pro and purchases | Night paywall (art, benefits, plans, terms line, Play legal text), billing via RevenueCat Android or Play Billing, Restore, Manage subscription, the gates (period, chips, top roads, video, terrain), the 3rd-trip trigger after the summary | Paywall offer selection and price-terms choice; Play-specific string keys. Board: Play products, RevenueCat Android, tester-Pro rule |
| B7 | Video and Terrain (Pro) | MP4 encoder (MediaCodec, 30 fps, 5 s, 10 Mbps H.264), looping preview; Terrain tile client (base URL, no cookies, 20/90 s, 6 parallel, 200 MB cache, raw PNG decode), land-cover decode, Terrain placeholder and states | `CardVideo.Timing`, `CardMotion`, `TerrainCardContent` builder, `TerrainCardArt.runs`, tile URL/path builder and cache policy constants |

---

## 15. Discrepancies and risks (decide before porting)
1. **docs/pro.md is out of date.** Its table lists Pro as the map, filters and video only. The code also gates the **Terrain card**, and the paywall advertises it. Print is also a free picture card.
2. **Delete all data** is one confirmation. SCREENS A11 asks for two steps plus typing DELETE. Its text and the trip-delete text say "this iPhone" and don't mention iCloud (SCREENS A4).
3. **Two places-line rules.** `TripFormatting.placesLine` (regions first) differs from `TripPlaceSummary.names` (countries when there is more than one country). The pushed detail uses the first for its places line and the second for the header and counts.
4. **Two "noun" rules.** `TripPlaceSummary.noun` uses the first country code. `ShareCardText.placeCount` uses the first region's code prefix.
5. **Two 30-day rules.** `MyMapLogic.filtered` uses "calendar −30 days". `ProPolicy` uses 30 × 24 h. They can differ across a DST change.
6. **PRO badge font.** `.heavy` falls back to Inter-Regular. Android should match either the real render or the Designer's intent, decided once for both platforms.
7. **Spelling.** "Kilometres" in the Units picker vs "kilometer(s)" in the stats label.
8. **Duplicate road name.** `ShareCardText.roadName` is the same as core `TripDisplay.roadName`.
9. **Unused route animation.** `TripMapView.animateDraw` is never turned on, so no route-draw animation ships on iOS.
10. **Starting career distance.** It is never set in release, so the "Career miles" Print stat and "Million reached" depend on trips only.
11. **Apple wording.** iOS-specific copy needs Android versions: "iPhone", "iOS stopped the app", "Apple Account", "iCloud", the paywall legal text, the EULA link, the manage-subscriptions URL.

**Key files:** `C:\Users\r.bacevicius\Documents\roadprint\App\Home\{HomeView,RecordingModel,TripDetailView,ElevationChartView,MyMapView,YouView,ImportExportViews,ImportExportService,RecoverySheet,AllTripsView,TripFormatting,MainTabView}.swift`, `App\Share\*.swift`, `App\Purchases\*.swift`, `App\Map\{TripMapView,MapSceneRenderer}.swift`, `App\Design\{Tokens.generated,RoadSign,RoadSigns.generated,RPButtonStyle,RPCard}.swift`, `App\Settings\{AppSettings,FirstLaunchView}.swift`, `RoadPrintCore\Sources\RoadPrintCore\Trip\{ProPolicy,TripDisplay,TripSummaryInfo,TripImporter}.swift`, `android\core-android\Sources\AndroidCore\AndroidCore.swift`. The current facade has open/start/recording/addFixes/flush/end/list/detail/delete/importFile/defaultUnit.
