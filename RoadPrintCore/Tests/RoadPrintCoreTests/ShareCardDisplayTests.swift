import Foundation
import Testing
@testable import RoadPrintCore

private func i80Summary() throws -> TripShareSummary {
    let raw = try Fixtures.points("i80-ui-test")
    let trip = TripProcessor(placeIndex: try PlaceIndex.bundled(), roadIndex: try RoadIndex.bundled())
        .process(Trip(id: UUID(uuidString: "6C0E4F9A-1B7D-4C8E-9A52-0D3F5E7A1B22")!, createdAt: t0, points: raw))
    return try #require(TripShareSummary.make(from: trip, options: ShareOptions(includeRoute: true, timeZone: TimeZone(identifier: "UTC")!)))
}

@Test func mapLayoutsMatchTheIOSCards() {
    let night = ShareCardGeometry.map(.nightHighway, hasElevation: true)
    #expect(night.top == 0 && night.height == 333.33)
    #expect(night.labels.regionBand?.lowerBound == 113)
    #expect(abs((night.labels.regionBand?.upperBound ?? 0) - 273.33) < 1e-9)
    let atlas = ShareCardGeometry.map(.roadAtlas, hasElevation: false)
    #expect(atlas.top == 133.33 && atlas.height == 300)
    #expect(atlas.labels.regionBand == nil)
    #expect(ShareCardGeometry.shift(.nightHighway, hasElevation: false) == 52)
    #expect(ShareCardGeometry.shift(.roadAtlas, hasElevation: false) == 40)
}

@Test func placeCountWords() {
    let us = TripPlaces(countries: [PlaceRef(code: "US", name: "United States")],
                        regions: [PlaceRef(code: "US-UT", name: "Utah"), PlaceRef(code: "US-NV", name: "Nevada")])
    #expect(ShareCardDisplay.placeCount(us)! == (2, "states"))
    #expect(ShareCardDisplay.title(us) == "Utah → Nevada")
    let one = TripPlaces(countries: [PlaceRef(code: "CA", name: "Canada")], regions: [PlaceRef(code: "CA-BC", name: "British Columbia")])
    #expect(ShareCardDisplay.placeCount(one)! == (1, "province"))
    let two = TripPlaces(countries: [PlaceRef(code: "FR", name: "France"), PlaceRef(code: "DE", name: "Germany")], regions: [])
    #expect(ShareCardDisplay.placeCount(two)! == (2, "countries"))
    #expect(ShareCardDisplay.title(two) == "France → Germany")
    #expect(ShareCardDisplay.placeCount(TripPlaces()) == nil)
}

@Test func elevationShapeKeepsFlatTripsLow() {
    let flat = ElevationProfile(series: [[.init(distance: 0, altitude: 100), .init(distance: 10, altitude: 110)]],
                                summit: .init(distance: 10, altitude: 110), totalDistance: 10, yMin: 0, yMax: 200,
                                xTicks: [], yTicks: [], distanceUnit: .kilometer, altitudeUnit: .meter)
    let shape = ShareCardElevationShape.make(flat)!
    #expect(shape.series[0][1].x == 1)
    #expect(abs(shape.series[0][1].y - 10.0 / 60) < 1e-9)
}

@Test func i80NightHighwayCard() throws {
    let s = try i80Summary()
    let card = ShareCardDisplay.make(summary: s, style: .nightHighway, unit: .miles, places: try PlaceIndex.bundled(),
                                     startLabel: "Salt Lake City area", endLabel: "Sacramento area")
    #expect(card.scene != nil)
    #expect(card.scene?.width == 360)
    #expect(card.chips.first == .duration)
    #expect(card.stats.prefix(2) == [.distance, .hours])
    // The UI-test fixture stays in Utah.
    #expect(card.title == "Utah")
    #expect(card.crossedCodes == ["US", "US-UT"])
    #expect(card.mainRoadName == card.mainRoad.map(TripDisplay.roadName))
    #expect(card.printTitle == ["Salt Lake City area", "Sacramento area"])
    // No scene for the cards that draw their own map.
    #expect(ShareCardDisplay.make(summary: s, style: .print, unit: .miles, places: try PlaceIndex.bundled()).scene == nil)
}

@Test func detailsHideTheElevationChipsStatsAndSign() throws {
    let summary = try i80Summary()
    let full = ShareCardDisplay.make(summary: summary, style: .nightHighway, unit: .miles, places: nil)
    let night = ShareCardDisplay.make(summary: summary, style: .nightHighway, unit: .miles, places: nil,
                                      hideElevation: true, hidden: ["duration", ShareCardDisplay.roadDetail])
    #expect(night.elevation == nil)
    #expect(night.shift == ShareCardGeometry.noElevationShift)
    #expect(night.mapHeight == ShareCardGeometry.map(.nightHighway, hasElevation: false).height)
    #expect(night.chips == full.chips.filter { $0 != .duration })
    #expect(night.mainRoad == nil && night.mainRoadName == nil)
    #expect(night.routeHasAltitude == full.routeHasAltitude)
    let atlas = ShareCardDisplay.make(summary: summary, style: .roadAtlas, unit: .miles, places: nil, hidden: ["duration", "summit"])
    #expect(atlas.stats == full.stats.filter { $0 != .hours && $0 != .summit })
    // Not hidden: the elevation stays as it was.
    #expect(atlas.elevation == ShareCardDisplay.make(summary: summary, style: .roadAtlas, unit: .miles, places: nil).elevation)
}
