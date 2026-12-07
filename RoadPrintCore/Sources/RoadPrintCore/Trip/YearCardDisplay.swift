import Foundation

/// The Year Card (docs/designs/year-card.md): one picture of a driver's year on the road, offered from
/// Dec 1 to Jan 31. Decided here, drawn by iOS App/Share/YearCard.swift and Android share/YearCard.kt.
/// Only tracked trips count: there is no driver-entered number on the card (board, 2026-12-07).
public struct YearCardDisplay: Sendable, Codable, Equatable {
    /// The card is offered only for a year with at least this many trips.
    public static let minimumTrips = 3
    /// "Show map" starts off below this many states, regions or countries…
    public static let minimumPlaces = 3
    /// …or when one road carries at least this share of the trips (a regular lane). Three quarters, not half:
    /// an over-the-road driver often runs one interstate on half their trips, and the map is the card's picture.
    public static let laneShare = 0.75
    /// A highest point lower than this is shown only when it is a named pass.
    public static let minimumSummitMeters = 1_000.0
    public static let mapHeight = MyMapCardDisplay.mapHeight
    /// As the My map card, but the network starts lower to leave room for the title.
    public static let mapInsets = ViewportInsets(top: 140, left: 2, bottom: 64.7, right: 2)

    public struct HighestPoint: Sendable, Codable, Equatable {
        /// Whole metres (one number per trip, ROA-132); the app converts to feet for miles drivers.
        public var altitudeMeters: Double
        /// "Donner Summit" when it is a known pass (`NamedSummit`).
        public var name: String?
    }

    /// The card's year; 0 when the card was asked for "this season" outside Dec–Jan.
    public var year: Int
    /// The season is open for `year` and it has at least `minimumTrips` trips: show the banner and the row.
    public var offered: Bool
    public var unit: DistanceUnit
    /// The year's total in the display unit (`DistanceUnit.displayValue`).
    public var distance: Double
    public var tripCount: Int
    public var placeCount: Int?
    public var placeNoun: String?
    /// The year's first trip (the card shows its month and year only).
    public var since: Date?
    /// The road most trips were on, when at least two were.
    public var topRoad: MyMapDisplay.TopRoadRow?
    public var highestPoint: HighestPoint?
    /// "Show map" on or off when the sheet opens.
    public var defaultShowMap: Bool
    public var mapHeight: Double
    public var heat: HeatScene?
    public var labels: [MyMapCardDisplay.Label]

    /// The year the card is offered for: Y from Dec 1 of Y to Jan 31 of Y+1 in `calendar`'s time zone, else nil.
    public static func targetYear(now: Date, calendar: Calendar) -> Int? {
        let parts = calendar.dateComponents([.year, .month], from: now)
        guard let year = parts.year, let month = parts.month else { return nil }
        switch month {
        case 12: return year
        case 1: return year - 1
        default: return nil
        }
    }

    /// The trips that started in `year`, in the part of the world where most of them are.
    public static func yearTrips(_ trips: [HeatTripInfo], year: Int, calendar: Calendar) -> [HeatTripInfo] {
        let inYear = trips.filter { calendar.component(.year, from: $0.date) == year }
        return MyMapRules.inArea(inYear, MyMapRules.shownArea(inYear, chosen: nil))
    }

    /// The year the Drive banner offers, from trip start dates alone (cheap enough for the Drive tab):
    /// the season's year when it has at least `minimumTrips` trips, else nil. The sheet then uses `make`.
    public static func offeredYear(tripDates: [Date], now: Date, calendar: Calendar) -> Int? {
        guard let year = targetYear(now: now, calendar: calendar) else { return nil }
        let count = tripDates.filter { calendar.component(.year, from: $0) == year }.count
        return count >= minimumTrips ? year : nil
    }

    /// The highest of the trips' highest points, when it is a named pass or at least `minimumSummitMeters`.
    public static func highestPoint(_ summits: [RoutePoint]) -> HighestPoint? {
        var best: (point: RoutePoint, altitude: Double)?
        for point in summits {
            guard let altitude = point.altitude else { continue }
            if best == nil || altitude > best!.altitude { best = (point, altitude) }
        }
        guard let best else { return nil }
        let name = NamedSummit.name(at: best.point)
        guard name != nil || best.altitude >= minimumSummitMeters else { return nil }
        return HighestPoint(altitudeMeters: best.altitude.rounded(), name: name)
    }

    /// Whether "Show map" starts on: the year crosses enough places and no single road dominates it.
    public static func defaultShowMap(placeCount: Int, topRoadTrips: Int, tripCount: Int) -> Bool {
        placeCount >= minimumPlaces && Double(topRoadTrips) < laneShare * Double(tripCount)
    }

    /// The card for `year` (0: this season's year, if the season is open). `scene: false` skips the heat
    /// scene, for a cheap "is it offered?" check.
    public static func make(trips stored: [HeatTripInfo], year requested: Int, now: Date, calendar: Calendar,
                            unit: DistanceUnit, places index: PlaceIndex?, scene: Bool = true) -> YearCardDisplay {
        let season = targetYear(now: now, calendar: calendar)
        let year = requested == 0 ? (season ?? 0) : requested
        let trips = year == 0 ? [] : yearTrips(stored, year: year, calendar: calendar)
        let count = MyMapRules.placeCount(trips)
        let top = MyMapRules.topRoads(trips, limit: 1).first
        var heat: HeatScene?
        if scene, let index {
            let map = HeatMap.make(routes: trips.map(\.segments))
            if !map.lines.isEmpty {
                heat = try? MapSceneBuilder.buildHeat(map, places: index, size: (ShareCardGeometry.width, mapHeight),
                                                      insets: mapInsets, labels: MyMapCardDisplay.mapLabels)
            }
        }
        let crossed = Set(trips.flatMap { ($0.regions + $0.countries).map(\.code) })
        return YearCardDisplay(
            year: year, offered: year != 0 && season == year && trips.count >= minimumTrips, unit: unit,
            distance: unit.displayValue(meters: trips.reduce(0) { $0 + $1.distanceMeters }), tripCount: trips.count,
            placeCount: count?.count, placeNoun: count?.noun, since: trips.map(\.date).min(),
            topRoad: top.flatMap { $0.trips >= 2
                ? MyMapDisplay.TopRoadRow(road: $0.road, name: $0.name, trips: $0.trips, distance: unit.displayValue(meters: $0.meters))
                : nil },
            highestPoint: highestPoint(trips.compactMap(\.summit)),
            defaultShowMap: defaultShowMap(placeCount: count?.count ?? 0, topRoadTrips: top?.trips ?? 0, tripCount: trips.count),
            mapHeight: mapHeight, heat: heat, labels: heat.map { MyMapCardDisplay.labels($0.map, crossed: crossed) } ?? [])
    }
}
