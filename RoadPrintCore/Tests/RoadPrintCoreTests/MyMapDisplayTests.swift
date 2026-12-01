import Foundation
import Testing
@testable import RoadPrintCore

private let utcCalendar: Calendar = {
    var c = Calendar(identifier: .gregorian)
    c.timeZone = TimeZone(identifier: "UTC")!
    return c
}()

private let now = Date(timeIntervalSince1970: 1_790_000_000)

private func heatTrip(daysAgo: Double, lat: Double = 40, lon: Double = -111, road: String? = "80",
                      regions: [PlaceRef] = [PlaceRef(code: "US-UT", name: "Utah")]) -> HeatTripInfo {
    let points = (0..<20).map { RoutePoint(latitude: lat + Double($0) * 0.01, longitude: lon + Double($0) * 0.02, altitude: nil) }
    return HeatTripInfo(id: UUID(), date: now.addingTimeInterval(-daysAgo * 86_400), distanceMeters: 10_000,
                        segments: [RouteSegment(points: points)], regions: regions,
                        countries: [PlaceRef(code: lon < -25 ? "US" : "FR", name: lon < -25 ? "United States" : "France")],
                        mainRoad: road.map { MainRoad(network: .usInterstate, ref: $0) }, area: .of(latitude: lat, longitude: lon))
}

private func display(_ trips: [HeatTripInfo], _ filter: HeatMapFilter = HeatMapFilter(), pro: Bool) -> MyMapDisplay {
    MyMapDisplay.make(trips: trips, filter: filter, entitlement: pro ? .pro : .free, now: now, calendar: utcCalendar,
                      unit: .miles, places: nil, width: nil)
}

@Test func worldAreasMatchTheIOSBoxes() {
    #expect(HeatWorldArea.of(latitude: 40, longitude: -111) == .northAmerica)
    #expect(HeatWorldArea.of(latitude: -33, longitude: -70) == .southAmerica)
    #expect(HeatWorldArea.of(latitude: 48, longitude: 2) == .europe)
    #expect(HeatWorldArea.of(latitude: -33, longitude: 151) == .oceania)
    #expect(HeatWorldArea.of(latitude: 25, longitude: 45) == .asia)
    #expect(HeatWorldArea.of(latitude: 0, longitude: 20) == .africa)
}

@Test func emptyAndOutsideWindowStates() {
    #expect(display([], pro: false).state == .empty)
    #expect(display([], pro: false).subtitleKind == .everyRoad)
    let old = display([heatTrip(daysAgo: 60)], pro: false)
    #expect(old.state == .outsideWindow)
    #expect(display([heatTrip(daysAgo: 60)], pro: true).state == .map)
}

@Test func freeDriversStayOnTheLast30DaysWithNoFilters() {
    let d = display([heatTrip(daysAgo: 2), heatTrip(daysAgo: 45)], HeatMapFilter(period: .allTime, year: 2026, road: "I-80"), pro: false)
    #expect(d.filter == HeatMapFilter(period: .last30Days))
    #expect(d.tripCount == 1)
    #expect(d.subtitleKind == .last30)
    #expect(d.showYearChip)
}

@Test func proFiltersAndSubtitle() {
    let trips = [heatTrip(daysAgo: 2), heatTrip(daysAgo: 400, road: "15"), heatTrip(daysAgo: 3, road: nil)]
    let all = display(trips, pro: true)
    #expect(all.subtitleKind == .since)
    #expect(all.since == trips[1].date)
    #expect(all.roads == ["I-15", "I-80"])
    #expect(all.topRoads.map(\.name) == ["I-15", "I-80"] || all.topRoads.map(\.name) == ["I-80", "I-15"])
    let road = display(trips, HeatMapFilter(road: "I-80"), pro: true)
    #expect(road.tripCount == 1)
    #expect(road.subtitleKind == .filters && road.subtitleParts == ["I-80"])
    #expect(road.isNarrowed)
    // Top roads ignore the road filter, so the chosen road keeps its place.
    #expect(road.topRoads.count == 2)
    let none = display(trips, HeatMapFilter(road: "I-5"), pro: true)
    #expect(none.state == .noMatch)
}

@Test func areaPickerOnlyWithTwoParts() {
    let trips = [heatTrip(daysAgo: 1), heatTrip(daysAgo: 2), heatTrip(daysAgo: 3, lat: 48, lon: 2, regions: [PlaceRef(code: "FR-IDF", name: "Île-de-France")])]
    let d = display(trips, pro: true)
    #expect(d.areas == [.northAmerica, .europe])
    #expect(d.shownArea == .northAmerica)
    #expect(d.tripCount == 2)
    #expect(display(trips, HeatMapFilter(area: .europe), pro: true).tripCount == 1)
}

@Test func aspectIsClamped() {
    #expect(MyMapRules.aspect([]) == 1.15)
    let wide = heatTrip(daysAgo: 1)
    #expect((1.0...1.55).contains(MyMapRules.aspect([wide])))
    #expect(MyMapRules.legendMax(3) == 8)
}

@Test func myMapCardLabelsDrivenPlacesAndNeighbours() throws {
    let trips = [heatTrip(daysAgo: 1)]
    let card = MyMapCardDisplay.make(trips: trips, filter: HeatMapFilter(), entitlement: .pro, now: now, calendar: utcCalendar,
                                     unit: .miles, places: try PlaceIndex.bundled())
    #expect(card.tripCount == 1)
    #expect(card.topRoad?.name == "I-80")
    #expect(card.heat?.map.width == 360)
    #expect(card.labels.allSatisfy { $0.opacity == 0.42 || $0.opacity == 0.22 })
}
