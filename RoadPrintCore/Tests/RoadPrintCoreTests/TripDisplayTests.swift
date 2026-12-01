import Foundation
import Testing
@testable import RoadPrintCore

// List-row and detail display values (Android app 0.1; AGENTS.md §7 rule 9).

private func processedI80() throws -> Trip {
    let points = try Fixtures.points("i80-slc-sac")
    let trip = Trip(id: UUID(uuidString: "6F9619FF-8B86-D011-B42D-00C04FC964FF")!, createdAt: points[0].timestamp,
                    status: .recording, points: points, endedAt: points[points.count - 1].timestamp)
    return TripProcessor(placeIndex: try PlaceIndex.bundled(), roadIndex: try RoadIndex.bundled()).process(trip)
}

@Test func rowShowsRoundedDistanceAndEveryPlace() throws {
    let trip = try processedI80()
    let km = TripDisplay.row(trip, unit: .kilometers)
    #expect(km.distance == (trip.summary!.distanceMeters / 1000).rounded())
    #expect(km.places == ["Utah", "Nevada", "California"])
    #expect(km.status == .completed)
    let mi = TripDisplay.row(trip, unit: .miles)
    #expect(mi.distance == (trip.summary!.distanceMeters / 1609.344).rounded())
}

@Test func detailHasSceneRoadSummitAndUnits() throws {
    let trip = try processedI80()
    let km = TripDisplay.detail(trip, unit: .kilometers, places: try PlaceIndex.bundled(), size: (390, 460))
    #expect(km.scene != nil)
    #expect(km.mainRoad?.ref == "80")
    #expect(km.mainRoadName == "I-80")
    #expect(km.placesNoun == .states)
    #expect(km.headerPlaces == ["Utah", "Nevada", "California"])
    #expect(km.altitudeUnit == .meter)
    let summitMeters = try #require(trip.route?.summit?.altitude)
    #expect(km.summitAltitude == summitMeters.rounded())
    let mi = TripDisplay.detail(trip, unit: .miles, places: nil, size: (390, 460))
    #expect(mi.altitudeUnit == .foot)
    #expect(mi.summitAltitude == (summitMeters.rounded() / 0.3048).rounded())
    #expect(mi.scene == nil)   // no place index, no scene
}

@Test func headerPlacesShortenLongLists() {
    var trip = Trip(createdAt: Date(timeIntervalSince1970: 0), status: .completed)
    trip.places = TripPlaces(countries: ["LT", "PL", "CZ", "DE", "AT"].map { PlaceRef(code: $0, name: $0) })
    let detail = TripDisplay.detail(trip, unit: .kilometers, places: nil, size: (390, 460))
    #expect(detail.headerPlaces == ["LT", "…", "AT"])
    #expect(detail.placesNoun == .countries)
    #expect(detail.scene == nil)
}

@Test func needsProcessingMatchesTheIOSRule() {
    let point = TrackPoint(latitude: 47, longitude: 11, timestamp: Date(timeIntervalSince1970: 0), horizontalAccuracy: 5)
    #expect(Trip(createdAt: .distantPast, status: .completed, points: [point]).needsProcessing)
    #expect(!Trip(createdAt: .distantPast, status: .recording, points: [point]).needsProcessing)
    #expect(!Trip(createdAt: .distantPast, status: .completed).needsProcessing)
}

@Test func displayValuesRoundTripAsJSON() throws {
    let trip = try processedI80()
    let detail = TripDisplay.detail(trip, unit: .kilometers, places: try PlaceIndex.bundled(), size: (390, 460))
    let encoder = JSONEncoder()
    encoder.dateEncodingStrategy = .millisecondsSince1970
    let decoder = JSONDecoder()
    decoder.dateDecodingStrategy = .millisecondsSince1970
    let decoded = try decoder.decode(TripDetailDisplay.self, from: encoder.encode(detail))
    #expect(decoded.places == detail.places)
    #expect(decoded.placesNoun == detail.placesNoun)
    #expect(decoded.scene?.routes.count == detail.scene?.routes.count)
}

@Test func roadNamesAndAreaLabels() throws {
    #expect(TripDisplay.roadName(MainRoad(network: .usHighway, ref: "50")) == "US-50")
    #expect(TripDisplay.roadName(MainRoad(network: .eRoad, ref: "E40")) == "E40")
    let trip = try processedI80()
    let detail = TripDisplay.detail(trip, unit: .kilometers, places: try PlaceIndex.bundled(), areas: try AreaNamer.bundled(),
                                    areaLabel: { "\($0) area" }, size: (390, 460))
    let labels = [detail.scene?.startArea?.label?.text, detail.scene?.endArea?.label?.text].compactMap { $0 }
    #expect(labels.allSatisfy { $0.hasSuffix(" area") })
}

@Test func unprocessedTripsFallBackToComputedStats() {
    let t0 = Date(timeIntervalSince1970: 1_780_000_000)
    let points = (0..<30).map { TrackPoint(latitude: 47 + Double($0) * 0.001, longitude: 11, timestamp: t0.addingTimeInterval(Double($0) * 10), horizontalAccuracy: 5) }
    let trip = Trip(createdAt: t0, status: .completed, points: points, endedAt: t0.addingTimeInterval(300))
    let row = TripDisplay.row(trip, unit: .kilometers)
    #expect(row.distance > 0)
}

@Test func rowAndDetailCarryParityValues() throws {
    let trip = try processedI80()
    let row = TripDisplay.row(trip, unit: .miles)
    #expect(abs(row.distanceExact - trip.summary!.distanceMeters / 1609.344) < 1e-9)
    #expect(row.mainRoadName == "I-80")
    #expect(row.placesLine == ["Utah", "Nevada", "California"])
    #expect(row.movingSeconds == trip.summary!.movingTimeSeconds)
    let detail = TripDisplay.detail(trip, unit: .miles, places: nil, otherTripsMeters: 1_609_344, size: (390, 460))
    #expect(detail.hasMap && detail.hasRouteLine)
    #expect(detail.career.total == Int(DistanceUnit.miles.displayValue(meters: 1_609_344 + trip.summary!.distanceMeters)))
    #expect(detail.career.added == Int(DistanceUnit.miles.displayValue(meters: trip.summary!.distanceMeters)))
    #expect(!detail.career.goalReached && detail.career.afterFraction > detail.career.beforeFraction)
    let profile = try #require(detail.profile)
    #expect(profile.distanceUnit == .mile && profile.altitudeUnit == .foot)
    #expect(!profile.series.isEmpty && !profile.xTicks.isEmpty && !profile.yTicks.isEmpty)
}
