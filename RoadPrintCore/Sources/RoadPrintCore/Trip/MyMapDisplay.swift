import Foundation

// "My map" decided in the core. Android draws it from `MyMapDisplay`. iOS App/Home/MyMapView.swift uses
// `HeatWorldArea`, `HeatTripInfo`, `HeatMapFilter` and `MyMapRules` (under its older names WorldArea, HeatTrip,
// MapFilter and MyMapLogic) and App/Share/MyMapCard.swift the card's map layout; the screen's subtitle and
// states and the card's label choice are still iOS copies until after the App Store launch (AGENTS.md §7.9).

/// A part of the world that fits one map: trips in Europe and in America are never drawn together.
public enum HeatWorldArea: String, Sendable, Codable, CaseIterable {
    case northAmerica, southAmerica, europe, africa, asia, oceania

    /// Rough boxes: good enough to keep far-apart trips on separate maps.
    public static func of(latitude: Double, longitude: Double) -> HeatWorldArea {
        if longitude < -25 { return latitude >= 13 ? .northAmerica : .southAmerica }
        if longitude >= 110, latitude < 0 { return .oceania }
        if longitude >= 60 { return .asia }
        if latitude >= 36 { return .europe }
        if longitude >= 35, latitude >= 12 { return .asia }
        return .africa
    }
}

/// One processed trip: as much of it as the heat map and its filters need.
public struct HeatTripInfo: Sendable, Equatable {
    public var id: UUID
    public var date: Date
    public var distanceMeters: Double
    public var segments: [RouteSegment]
    public var regions: [PlaceRef]
    public var countries: [PlaceRef]
    public var mainRoad: MainRoad?
    /// Nil only for a trip with no position at all.
    public var area: HeatWorldArea?
    /// The trip's highest point (the Year Card's "Highest point").
    public var summit: RoutePoint?

    /// "I-80": the main road's name, which the road filter uses.
    public var road: String? { mainRoad.map(TripDisplay.roadName) }

    /// Nil for a trip that is still recording or isn't processed yet.
    public init?(_ trip: Trip) {
        guard trip.status != .recording, let route = trip.route else { return nil }
        let segments = route.segments.filter { $0.points.count > 1 }
        var area: HeatWorldArea?
        if let first = segments.first?.points.first {
            area = .of(latitude: first.latitude, longitude: first.longitude)
        } else if let start = route.start {
            area = .of(latitude: start.centerLatitude, longitude: start.centerLongitude)
        }
        self.init(id: trip.id, date: trip.startedAt ?? trip.createdAt, distanceMeters: trip.summary?.distanceMeters ?? 0,
                  segments: segments, regions: trip.places?.regions ?? [], countries: trip.places?.countries ?? [],
                  mainRoad: trip.mainRoad, area: area, summit: route.summit)
    }

    public init(id: UUID, date: Date, distanceMeters: Double, segments: [RouteSegment], regions: [PlaceRef],
                countries: [PlaceRef], mainRoad: MainRoad?, area: HeatWorldArea?, summit: RoutePoint? = nil) {
        self.id = id; self.date = date; self.distanceMeters = distanceMeters; self.segments = segments
        self.regions = regions; self.countries = countries; self.mainRoad = mainRoad; self.area = area
        self.summit = summit
    }
}

/// What "My map" shows.
public struct HeatMapFilter: Sendable, Codable, Equatable {
    public enum Period: String, Sendable, Codable { case last30Days, allTime }

    /// Nil: the part of the world with the most trips.
    public var area: HeatWorldArea?
    public var period: Period
    /// Only with `allTime`.
    public var year: Int?
    /// A region or country code.
    public var placeCode: String?
    public var road: String?

    public init(area: HeatWorldArea? = nil, period: Period = .allTime, year: Int? = nil, placeCode: String? = nil, road: String? = nil) {
        self.area = area; self.period = period; self.year = year; self.placeCode = placeCode; self.road = road
    }

    public var isNarrowed: Bool { (period == .allTime && year != nil) || placeCode != nil || road != nil }

    /// Free drivers stay on the last 30 days with the filters off (iOS resets the filter the same way).
    public func allowed(for entitlement: Entitlement) -> HeatMapFilter {
        entitlement == .pro ? self : HeatMapFilter(area: area, period: .last30Days)
    }
}

public enum MyMapRules {
    /// The parts of the world the trips are in, busiest first.
    public static func areas(_ trips: [HeatTripInfo]) -> [HeatWorldArea] {
        var counts: [HeatWorldArea: Int] = [:]
        for trip in trips { if let area = trip.area { counts[area, default: 0] += 1 } }
        return HeatWorldArea.allCases.filter { counts[$0] != nil }.sorted { counts[$0, default: 0] > counts[$1, default: 0] }
    }

    /// The chosen area while it has trips, otherwise the busiest. Nil when every trip is in one part of the world.
    public static func shownArea(_ trips: [HeatTripInfo], chosen: HeatWorldArea?) -> HeatWorldArea? {
        let all = areas(trips)
        guard all.count > 1 else { return nil }
        if let chosen, all.contains(chosen) { return chosen }
        return all.first
    }

    public static func inArea(_ trips: [HeatTripInfo], _ area: HeatWorldArea?) -> [HeatTripInfo] {
        guard let area else { return trips }
        return trips.filter { $0.area == nil || $0.area == area }
    }

    /// The trips of the shown area that pass the period, year, place and road filters.
    public static func filtered(_ trips: [HeatTripInfo], by filter: HeatMapFilter, now: Date, calendar: Calendar) -> [HeatTripInfo] {
        let cutoff = calendar.date(byAdding: .day, value: -30, to: now) ?? now
        return inArea(trips, shownArea(trips, chosen: filter.area)).filter { trip in
            switch filter.period {
            case .last30Days:
                if trip.date < cutoff { return false }
            case .allTime:
                if let year = filter.year, calendar.component(.year, from: trip.date) != year { return false }
            }
            if let code = filter.placeCode, !(trip.regions + trip.countries).contains(where: { $0.code == code }) { return false }
            if let road = filter.road, trip.road != road { return false }
            return true
        }
    }

    /// Newest first.
    public static func years(_ trips: [HeatTripInfo], calendar: Calendar) -> [Int] {
        Set(trips.map { calendar.component(.year, from: $0.date) }).sorted(by: >)
    }

    static func distinct(_ refs: [PlaceRef]) -> [PlaceRef] {
        var seen = Set<String>()
        return refs.filter { seen.insert($0.code).inserted }
    }

    /// The countries when the trips cross more than one, otherwise the regions. By name.
    public static func places(_ trips: [HeatTripInfo]) -> [PlaceRef] {
        let countries = distinct(trips.flatMap(\.countries))
        let refs = countries.count > 1 ? countries : distinct(trips.flatMap(\.regions))
        return refs.sorted { $0.name.localizedCaseInsensitiveCompare($1.name) == .orderedAscending }
    }

    public struct TopRoad: Sendable, Codable, Equatable {
        public var road: MainRoad
        /// "I-80": also the road filter's value.
        public var name: String
        public var trips: Int
        public var meters: Double
    }

    /// The roads most trips were mostly on, busiest first.
    public static func topRoads(_ trips: [HeatTripInfo], limit: Int = 5) -> [TopRoad] {
        var groups: [String: TopRoad] = [:]
        for trip in trips {
            guard let road = trip.mainRoad, let name = trip.road else { continue }
            let before = groups[name]
            groups[name] = TopRoad(road: road, name: name, trips: (before?.trips ?? 0) + 1, meters: (before?.meters ?? 0) + trip.distanceMeters)
        }
        return Array(groups.values.sorted {
            $0.trips != $1.trips ? $0.trips > $1.trips
                : $0.meters != $1.meters ? $0.meters > $1.meters
                : $0.name.localizedStandardCompare($1.name) == .orderedAscending
        }.prefix(limit))
    }

    public static func roads(_ trips: [HeatTripInfo]) -> [String] {
        Set(trips.compactMap(\.road)).sorted { $0.localizedStandardCompare($1) == .orderedAscending }
    }

    /// (38, "states"): what the trips cross, with its word key (as the share cards).
    public static func placeCount(_ trips: [HeatTripInfo]) -> (count: Int, noun: String)? {
        ShareCardDisplay.placeCount(TripPlaces(countries: distinct(trips.flatMap(\.countries)), regions: distinct(trips.flatMap(\.regions))))
    }

    /// Width over height of the map, so a wide country gets a wide map and no empty band.
    public static func aspect(_ trips: [HeatTripInfo]) -> Double {
        var south = Double.infinity, north = -Double.infinity, west = Double.infinity, east = -Double.infinity
        for trip in trips {
            for segment in trip.segments {
                for point in segment.points {
                    south = min(south, point.latitude); north = max(north, point.latitude)
                    west = min(west, point.longitude); east = max(east, point.longitude)
                }
            }
        }
        guard south.isFinite, west.isFinite, north > south else { return 1.15 }
        let width = (east - west) * cos((south + north) / 2 * .pi / 180)
        return min(1.55, max(1.0, width / (north - south)))
    }

    /// The right end of the legend: the busiest road, or the scale's floor when nothing is busy yet.
    public static func legendMax(_ maxCount: Int) -> Int { max(maxCount, HeatMap.fullScaleCount) }
}

/// Everything the My map tab shows, as values (the app adds its strings and draws the heat scene).
public struct MyMapDisplay: Sendable, Codable, Equatable {
    public enum State: String, Sendable, Codable {
        /// No processed trips at all.
        case empty
        /// Free, with only trips older than 30 days.
        case outsideWindow
        /// Trips, but none pass the filters.
        case noMatch
        case map
    }

    public enum SubtitleKind: String, Sendable, Codable {
        /// "Every road you drive, on one map."
        case everyRoad
        /// The active filters joined " · ", plus "Last 30 days" when `appendLast30`.
        case filters
        /// "Your last 30 days of trips"
        case last30
        /// "Every recorded trip since \(month year of `since`)"
        case since
    }

    public struct Place: Sendable, Codable, Equatable {
        public var code: String
        public var name: String
    }

    /// A Top roads row: the road, its name, how many trips and their distance in the display unit.
    public struct TopRoadRow: Sendable, Codable, Equatable {
        public var road: MainRoad
        public var name: String
        public var trips: Int
        public var distance: Double
    }

    public var state: State
    /// The filter as it applies (free drivers: last 30 days, no filters).
    public var filter: HeatMapFilter
    public var subtitleKind: SubtitleKind
    public var subtitleParts: [String]
    public var appendLast30: Bool
    public var since: Date?
    /// Shown as a picker only when there are two or more.
    public var areas: [HeatWorldArea]
    public var shownArea: HeatWorldArea?
    /// The year chip shows when the period is all time or the driver is free.
    public var showYearChip: Bool
    public var years: [Int]
    public var places: [Place]
    public var roads: [String]
    public var isNarrowed: Bool
    /// The share icon and Share my map: something is on the map.
    public var canShare: Bool
    /// The shown trips' total in the display unit (`DistanceUnit.displayValue`); the app writes "60.3K" above 10,000.
    public var distance: Double
    public var placeCount: Int?
    public var placeNoun: String?
    public var tripCount: Int
    /// Top roads over the trips matching every filter except the road.
    public var topRoads: [TopRoadRow]
    public var aspect: Double
    /// Laid out for the requested width and `width / aspect`; nil when nothing can be drawn (too short).
    public var heat: HeatScene?
    public var maxCount: Int
    public var legendMax: Int

    public static func make(trips stored: [HeatTripInfo], filter requested: HeatMapFilter, entitlement: Entitlement,
                            now: Date, calendar: Calendar, unit: DistanceUnit, places index: PlaceIndex?,
                            width: Double?) -> MyMapDisplay {
        let filter = requested.allowed(for: entitlement)
        let trips = ProPolicy.filterHeatTrips(stored, datedBy: \.date, entitlement: entitlement, now: now)
        let areas = MyMapRules.areas(trips)
        let shownArea = MyMapRules.shownArea(trips, chosen: filter.area)
        let here = MyMapRules.inArea(trips, shownArea)
        let visible = MyMapRules.filtered(trips, by: filter, now: now, calendar: calendar)
        let places = MyMapRules.places(here)

        // The subtitle (iOS MyMapScreen.subtitle).
        var kind = SubtitleKind.everyRoad, parts: [String] = [], since: Date?
        if !trips.isEmpty {
            if let code = filter.placeCode, let place = places.first(where: { $0.code == code }) { parts.append(place.name) }
            if let road = filter.road { parts.append(road) }
            if filter.period == .allTime, let year = filter.year { parts.append(String(year)) }
            if !parts.isEmpty {
                kind = .filters
            } else if filter.period == .last30Days {
                kind = .last30
            } else {
                kind = .since
                since = here.map(\.date).min()
            }
        }

        let state: State = trips.isEmpty ? (stored.isEmpty ? .empty : .outsideWindow) : visible.isEmpty ? .noMatch : .map
        let others = HeatMapFilter(area: filter.area, period: filter.period, year: filter.year, placeCode: filter.placeCode, road: nil)
        let count = MyMapRules.placeCount(visible)
        let aspect = MyMapRules.aspect(visible)
        var heat: HeatScene?
        if state == .map, let width, width > 100, let index {
            let map = HeatMap.make(routes: visible.map(\.segments))
            if !map.lines.isEmpty {
                heat = try? MapSceneBuilder.buildHeat(map, places: index, size: (width, width / aspect),
                                                      insets: ViewportInsets(top: 22, left: 18, bottom: 22, right: 18))
            }
        }
        let maxCount = heat?.maxCount ?? 0
        return MyMapDisplay(
            state: state, filter: filter, subtitleKind: kind, subtitleParts: parts,
            appendLast30: kind == .filters && filter.period == .last30Days, since: since,
            areas: areas, shownArea: shownArea, showYearChip: filter.period == .allTime || entitlement != .pro,
            years: MyMapRules.years(here, calendar: calendar), places: places.map { Place(code: $0.code, name: $0.name) },
            roads: MyMapRules.roads(here), isNarrowed: filter.isNarrowed, canShare: !visible.isEmpty,
            distance: unit.displayValue(meters: visible.reduce(0) { $0 + $1.distanceMeters }),
            placeCount: count?.count, placeNoun: count?.noun, tripCount: visible.count,
            topRoads: MyMapRules.topRoads(MyMapRules.filtered(trips, by: others, now: now, calendar: calendar)).map {
                TopRoadRow(road: $0.road, name: $0.name, trips: $0.trips, distance: unit.displayValue(meters: $0.meters))
            },
            aspect: aspect, heat: heat, maxCount: maxCount, legendMax: MyMapRules.legendMax(maxCount))
    }
}

/// The "Share my map" card (iOS App/Share/MyMapCard.swift): the shown trips' network on the night map, the
/// total, the busiest road and which region codes to label. Always the night palette.
public struct MyMapCardDisplay: Sendable, Codable, Equatable {
    /// 0–1100 px; the network in the box (72, 340)–(1008, 840) px.
    public static let mapHeight = 366.67
    public static let mapInsets = ViewportInsets(top: 91.3, left: 2, bottom: 64.7, right: 2)
    /// The card's label rules, closer to the lines: a busy network covers the driven countries.
    public static var mapLabels: MapLabelRules {
        var rules = ShareCardGeometry.cardLabels(height: mapHeight, band: true)
        rules.regionRouteClearance = 14
        return rules
    }

    /// A region code to draw and how bright: 0.42 where the driver has been, 0.22 next to it.
    public struct Label: Sendable, Codable, Equatable {
        public var text: String
        public var bounds: MapRect
        public var opacity: Double
    }

    public var unit: DistanceUnit
    /// The total in the display unit (`DistanceUnit.displayValue`).
    public var distance: Double
    public var tripCount: Int
    public var placeCount: Int?
    public var placeNoun: String?
    public var topRoad: MyMapDisplay.TopRoadRow?
    public var mapHeight: Double
    public var heat: HeatScene?
    public var labels: [Label]

    /// Only the places the driver has been and the places next to them; "next to" means their outlines'
    /// boxes touch (after growing the driven ones by 2 pt).
    public static func labels(_ scene: MapScene, crossed: Set<String>) -> [Label] {
        var boxes: [String: (minX: Double, minY: Double, maxX: Double, maxY: Double)] = [:]
        for outline in scene.outlines {
            var box = boxes[outline.place.code] ?? (.infinity, .infinity, -.infinity, -.infinity)
            for ring in outline.rings {
                for p in ring { box = (min(box.minX, p.x), min(box.minY, p.y), max(box.maxX, p.x), max(box.maxY, p.y)) }
            }
            boxes[outline.place.code] = box
        }
        let driven = crossed.compactMap { boxes[$0] }.filter { $0.minX.isFinite }.map { ($0.minX - 2, $0.minY - 2, $0.maxX + 2, $0.maxY + 2) }
        return scene.regionLabels.compactMap { label in
            guard let code = label.placeCode else { return nil }
            if crossed.contains(code) { return Label(text: label.text, bounds: label.bounds, opacity: 0.42) }
            guard let box = boxes[code], box.minX.isFinite,
                  driven.contains(where: { $0.0 <= box.maxX && box.minX <= $0.2 && $0.1 <= box.maxY && box.minY <= $0.3 }) else { return nil }
            return Label(text: label.text, bounds: label.bounds, opacity: 0.22)
        }
    }

    public static func make(trips stored: [HeatTripInfo], filter requested: HeatMapFilter, entitlement: Entitlement, now: Date,
                            calendar: Calendar, unit: DistanceUnit, places index: PlaceIndex?) -> MyMapCardDisplay {
        let filter = requested.allowed(for: entitlement)
        let trips = ProPolicy.filterHeatTrips(stored, datedBy: \.date, entitlement: entitlement, now: now)
        let shown = MyMapRules.filtered(trips, by: filter, now: now, calendar: calendar)
        var heat: HeatScene?
        let map = HeatMap.make(routes: shown.map(\.segments))
        if let index, !map.lines.isEmpty {
            heat = try? MapSceneBuilder.buildHeat(map, places: index, size: (ShareCardGeometry.width, mapHeight),
                                                  insets: mapInsets, labels: mapLabels)
        }
        let crossed = Set(shown.flatMap { ($0.regions + $0.countries).map(\.code) })
        let count = MyMapRules.placeCount(shown)
        let top = MyMapRules.topRoads(shown, limit: 1).first
        return MyMapCardDisplay(
            unit: unit, distance: unit.displayValue(meters: shown.reduce(0) { $0 + $1.distanceMeters }), tripCount: shown.count,
            placeCount: count?.count, placeNoun: count?.noun,
            topRoad: top.map { MyMapDisplay.TopRoadRow(road: $0.road, name: $0.name, trips: $0.trips, distance: unit.displayValue(meters: $0.meters)) },
            mapHeight: mapHeight, heat: heat, labels: heat.map { labels($0.map, crossed: crossed) } ?? [])
    }
}
