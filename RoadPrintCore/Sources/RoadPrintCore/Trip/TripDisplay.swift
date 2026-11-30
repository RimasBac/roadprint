import Foundation

// What a trips list row and a trip detail screen show, decided in the core (AGENTS.md §7 rule 9).
// Apps only map these values to localized text and draw. The Android app uses them now
// (docs/designs/android-app-0.1.md); iOS can adopt them after launch.

extension TripPlaceSummary.Noun: Codable {}

public extension Trip {
    /// Ended, with raw points, and not processed yet (the rule iOS TripProcessingService uses).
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

    public static func row(_ trip: Trip, unit: DistanceUnit) -> TripRowDisplay {
        TripRowDisplay(id: trip.id, startedAt: trip.startedAt ?? trip.createdAt, status: trip.status,
                       distance: unit.displayValue(meters: stats(trip).distanceMeters), unit: unit,
                       places: TripPlaceSummary.names(trip.places))
    }

    /// `areaLabel` turns a place name into the app's localized label (iOS: "\(name) area"). Only the
    /// already approximate start and end areas are named, never route points (see `AreaNamer`).
    public static func detail(_ trip: Trip, unit: DistanceUnit, places: PlaceIndex?, areas: AreaNamer? = nil,
                              areaLabel: (String) -> String = { $0 },
                              size: (w: Double, h: Double)) -> TripDetailDisplay {
        let names = TripPlaceSummary.names(trip.places)
        let tripStats = Self.stats(trip)
        let altitudeUnit: ProfileUnit = unit == .miles ? .foot : .meter
        let summit = trip.route?.summit?.altitude.map { (altitudeUnit == .foot ? $0 / 0.3048 : $0).rounded() }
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
            altitudeUnit: altitudeUnit, scene: scene)
    }
}
