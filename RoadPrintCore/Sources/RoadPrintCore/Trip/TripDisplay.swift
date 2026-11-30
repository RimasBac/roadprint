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
    /// The highest retained point, whole metres or feet (`altitudeUnit`).
    public var summitAltitude: Double?
    public var altitudeUnit: ProfileUnit
    /// Nil when the trip has no route (short trip) or the scene can't be laid out.
    public var scene: MapScene?
}

public enum TripDisplay {
    public static func row(_ trip: Trip, unit: DistanceUnit) -> TripRowDisplay {
        TripRowDisplay(id: trip.id, startedAt: trip.startedAt ?? trip.createdAt, status: trip.status,
                       distance: unit.displayValue(meters: trip.summary?.distanceMeters ?? 0), unit: unit,
                       places: TripPlaceSummary.names(trip.places))
    }

    public static func detail(_ trip: Trip, unit: DistanceUnit, places: PlaceIndex?,
                              size: (w: Double, h: Double)) -> TripDetailDisplay {
        let names = TripPlaceSummary.names(trip.places)
        let altitudeUnit: ProfileUnit = unit == .miles ? .foot : .meter
        let summit = trip.route?.summit?.altitude.map { (altitudeUnit == .foot ? $0 / 0.3048 : $0).rounded() }
        var scene: MapScene?
        if let places, let segments = trip.route?.segments, !segments.isEmpty {
            scene = try? MapSceneBuilder.build(input: MapSceneInput(trip: trip), places: places, size: size)
        }
        return TripDetailDisplay(
            id: trip.id, startedAt: trip.startedAt ?? trip.createdAt, endedAt: trip.effectiveEndedAt, status: trip.status,
            distance: unit.displayValue(meters: trip.summary?.distanceMeters ?? 0), unit: unit,
            movingSeconds: trip.summary?.movingTimeSeconds ?? 0, elapsedSeconds: trip.summary?.elapsedSeconds ?? 0,
            gapCount: trip.summary?.gapCount ?? 0, places: names, headerPlaces: TripPlaceSummary.headerNames(names),
            placesNoun: TripPlaceSummary.noun(trip.places), mainRoad: trip.mainRoad, summitAltitude: summit,
            altitudeUnit: altitudeUnit, scene: scene)
    }
}
