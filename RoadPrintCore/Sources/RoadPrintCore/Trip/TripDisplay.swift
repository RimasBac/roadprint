import Foundation

// What a trips list row and a trip detail screen show, decided in the core (AGENTS.md §7 rule 9).
// Apps only map these values to localized text and draw. The Android app uses them now
// (docs/designs/android-app-0.1.md); iOS uses `needsProcessing`, `roadName` and `placesLine` and adopts
// the rest after launch.

extension TripPlaceSummary.Noun: Codable {}

public extension Trip {
    /// Ended, with raw points, and not processed yet (iOS TripProcessingService processes these).
    var needsProcessing: Bool { status != .recording && summary == nil && !points.isEmpty }
}

public struct TripRowDisplay: Sendable, Codable, Equatable {
    public var id: UUID
    public var startedAt: Date
    public var status: TripStatus
    /// In `unit`, rounded by `DistanceUnit.displayValue`.
    public var distance: Double
    public var unit: DistanceUnit
    /// Every country or region, in visiting order (`TripPlaceSummary.names`).
    public var places: [String]
    /// The unrounded distance in `unit`, for "649.0 mi"-style rows (iOS TripFormatting.distance).
    public var distanceExact: Double
    public var movingSeconds: Double
    public var mainRoad: MainRoad?
    public var mainRoadName: String?
    /// Regions, or countries when there are none (iOS TripFormatting.placesLine), joined " · ".
    public var placesLine: [String]
}

/// The career line and bar on a trip summary (iOS TripDetailView), in whole display units.
public struct CareerDisplay: Sendable, Codable, Equatable {
    public var total: Int
    public var added: Int
    public var remaining: Int
    public var goalReached: Bool
    public var beforeFraction: Double
    public var afterFraction: Double
}

/// `ElevationProfile` as plain values for drawing the chart.
public struct ProfileDisplay: Sendable, Codable, Equatable {
    public struct Point: Sendable, Codable, Equatable {
        public var distance: Double
        public var altitude: Double
    }
    public struct Tick: Sendable, Codable, Equatable {
        public var value: Double
        public var unit: ProfileUnit
        public var isThousands: Bool
    }
    public var series: [[Point]]
    public var summit: Point
    public var totalDistance: Double
    public var yMin: Double
    public var yMax: Double
    public var xTicks: [Tick]
    public var yTicks: [Tick]
    public var distanceUnit: ProfileUnit
    public var altitudeUnit: ProfileUnit
}

public struct TripDetailDisplay: Sendable, Codable, Equatable {
    public var id: UUID
    public var startedAt: Date
    public var endedAt: Date?
    public var status: TripStatus
    public var distance: Double
    public var unit: DistanceUnit
    public var movingSeconds: Double
    public var elapsedSeconds: Double
    public var gapCount: Int
    public var places: [String]
    /// At most three names, or first, "…", last (`TripPlaceSummary.headerNames`).
    public var headerPlaces: [String]
    public var placesNoun: TripPlaceSummary.Noun
    public var mainRoad: MainRoad?
    /// "I-80", "US-50", "E40" (`TripDisplay.roadName`).
    public var mainRoadName: String?
    /// The highest retained point, whole metres or feet (`altitudeUnit`).
    public var summitAltitude: Double?
    public var altitudeUnit: ProfileUnit
    /// Nil when the trip has no route (short trip) or the scene can't be laid out.
    public var scene: MapScene?
    public var distanceExact: Double
    public var placesLine: [String]
    /// A map is shown (an area or any route points); a route line is drawn (otherwise the
    /// "too short to draw" note).
    public var hasMap: Bool
    public var hasRouteLine: Bool
    /// `NamedSummit` name of the highest point, if it is a known pass.
    public var summitName: String?
    public var career: CareerDisplay
    public var profile: ProfileDisplay?
}

public enum TripDisplay {
    /// The stored summary, or the stats computed from raw points for a trip not processed yet
    /// (as iOS TripDetailView does).
    public static func stats(_ trip: Trip) -> TripStats {
        trip.summary ?? TripAnalyzer().stats(for: trip)
    }

    /// "I-80", "US-50", "E40" (moved from iOS ShareCard.roadName).
    public static func roadName(_ road: MainRoad) -> String {
        switch road.network {
        case .usInterstate: "I-\(road.ref)"
        case .usHighway: "US-\(road.ref)"
        default: road.ref
        }
    }

    /// Regions, or countries when the trip has no regions (iOS TripFormatting.placesLine).
    public static func placesLine(_ places: TripPlaces?) -> [String] {
        guard let places else { return [] }
        return (places.regions.isEmpty ? places.countries : places.regions).map(\.name)
    }

    public static func row(_ trip: Trip, unit: DistanceUnit) -> TripRowDisplay {
        let s = stats(trip)
        return TripRowDisplay(id: trip.id, startedAt: trip.startedAt ?? trip.createdAt, status: trip.status,
                              distance: unit.displayValue(meters: s.distanceMeters), unit: unit,
                              places: TripPlaceSummary.names(trip.places), distanceExact: unit.convert(meters: s.distanceMeters),
                              movingSeconds: s.movingTimeSeconds, mainRoad: trip.mainRoad,
                              mainRoadName: trip.mainRoad.map(roadName), placesLine: placesLine(trip.places))
    }

    public static func career(otherTripsMeters: Double, thisTripMeters: Double, startingMeters: Double = 0,
                              unit: DistanceUnit) -> CareerDisplay {
        let c = CareerProgress(otherTripsMeters: otherTripsMeters, thisTripMeters: thisTripMeters,
                               startingMeters: startingMeters, unit: unit)
        return CareerDisplay(total: Int(unit.displayValue(meters: c.afterMeters)),
                             added: Int(unit.displayValue(meters: thisTripMeters)),
                             remaining: Int(unit.displayValue(meters: c.remainingMeters)),
                             goalReached: c.goalReached, beforeFraction: c.beforeFraction, afterFraction: c.afterFraction)
    }

    public static func profile(_ trip: Trip, unit: DistanceUnit) -> ProfileDisplay? {
        guard let route = trip.route,
              let p = ElevationProfile.make(route: route, unit: unit, tripDistanceMeters: stats(trip).distanceMeters) else { return nil }
        let point = { (s: ElevationProfile.Sample) in ProfileDisplay.Point(distance: s.distance, altitude: s.altitude) }
        let tick = { (t: ProfileTick) in ProfileDisplay.Tick(value: t.value, unit: t.unit, isThousands: t.isThousands) }
        return ProfileDisplay(series: p.series.map { $0.map(point) }, summit: point(p.summit), totalDistance: p.totalDistance,
                              yMin: p.yMin, yMax: p.yMax, xTicks: p.xTicks.map(tick), yTicks: p.yTicks.map(tick),
                              distanceUnit: p.distanceUnit, altitudeUnit: p.altitudeUnit)
    }

    /// `areaLabel` turns a place name into the app's localized label (iOS: "\(name) area"). Only the
    /// already approximate start and end areas are named, never route points (see `AreaNamer`).
    public static func detail(_ trip: Trip, unit: DistanceUnit, places: PlaceIndex?, areas: AreaNamer? = nil,
                              areaLabel: (String) -> String = { $0 }, otherTripsMeters: Double = 0,
                              size: (w: Double, h: Double)) -> TripDetailDisplay {
        let names = TripPlaceSummary.names(trip.places)
        let tripStats = Self.stats(trip)
        let altitudeUnit: ProfileUnit = unit == .miles ? .foot : .meter
        // Whole metres first, then feet (iOS TripMapView.altitudeText): one number on every screen and card.
        let summit = trip.route?.summit?.altitude.map { (altitudeUnit == .foot ? $0.rounded() / 0.3048 : $0.rounded()).rounded() }
        var scene: MapScene?
        if let places, let segments = trip.route?.segments, !segments.isEmpty {
            let route = trip.route
            let start = route?.start.flatMap { areas?.name(for: $0) }.map(areaLabel)
            // A trip shorter than the trim stores one circle as both ends: label it once (as iOS).
            let end = route?.start == route?.end ? nil : route?.end.flatMap { areas?.name(for: $0) }.map(areaLabel)
            scene = try? MapSceneBuilder.build(input: MapSceneInput(trip: trip, startLabel: start, endLabel: end),
                                               places: places, size: size)
        }
        return TripDetailDisplay(
            id: trip.id, startedAt: trip.startedAt ?? trip.createdAt, endedAt: trip.effectiveEndedAt, status: trip.status,
            distance: unit.displayValue(meters: tripStats.distanceMeters), unit: unit,
            movingSeconds: tripStats.movingTimeSeconds, elapsedSeconds: tripStats.elapsedSeconds,
            gapCount: tripStats.gapCount, places: names, headerPlaces: TripPlaceSummary.headerNames(names),
            placesNoun: TripPlaceSummary.noun(trip.places), mainRoad: trip.mainRoad,
            mainRoadName: trip.mainRoad.map(roadName), summitAltitude: summit,
            altitudeUnit: altitudeUnit, scene: scene,
            distanceExact: unit.convert(meters: tripStats.distanceMeters), placesLine: placesLine(trip.places),
            hasMap: trip.route.map { $0.start != nil || $0.segments.contains { !$0.points.isEmpty } } ?? false,
            hasRouteLine: trip.route?.segments.contains { !$0.points.isEmpty } ?? false,
            summitName: trip.route?.summit.flatMap { NamedSummit.name(at: $0) },
            career: career(otherTripsMeters: otherTripsMeters, thisTripMeters: tripStats.distanceMeters, unit: unit),
            profile: profile(trip, unit: unit))
    }
}
