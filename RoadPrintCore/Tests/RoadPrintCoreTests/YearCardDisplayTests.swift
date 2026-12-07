import Foundation
import Testing
@testable import RoadPrintCore

private let chicago: Calendar = {
    var c = Calendar(identifier: .gregorian)
    c.timeZone = TimeZone(identifier: "America/Chicago")!
    return c
}()

private func date(_ text: String, in calendar: Calendar = chicago) -> Date {
    let f = DateFormatter()
    f.calendar = calendar
    f.timeZone = calendar.timeZone
    f.locale = Locale(identifier: "en_US_POSIX")
    f.dateFormat = "yyyy-MM-dd HH:mm"
    return f.date(from: text)!
}

private func trip(_ day: String, lat: Double = 40, lon: Double = -111, road: String? = "80", miles: Double = 300,
                  regions: [String] = ["US-UT"], summit: RoutePoint? = nil) -> HeatTripInfo {
    let points = (0..<20).map { RoutePoint(latitude: lat + Double($0) * 0.01, longitude: lon + Double($0) * 0.02, altitude: nil) }
    return HeatTripInfo(id: UUID(), date: date(day + " 12:00"), distanceMeters: miles * DistanceUnit.metersPerMile,
                        segments: [RouteSegment(points: points)], regions: regions.map { PlaceRef(code: $0, name: $0) },
                        countries: [PlaceRef(code: lon < -25 ? "US" : "FR", name: lon < -25 ? "United States" : "France")],
                        mainRoad: road.map { MainRoad(network: .usInterstate, ref: $0) }, area: .of(latitude: lat, longitude: lon),
                        summit: summit)
}

private func card(_ trips: [HeatTripInfo], year: Int = 2026, now: String = "2026-12-18 12:00") -> YearCardDisplay {
    YearCardDisplay.make(trips: trips, year: year, now: date(now), calendar: chicago, unit: .miles, places: nil)
}

@Test func theSeasonRunsFromDecemberFirstToJanuaryThirtyFirst() {
    #expect(YearCardDisplay.targetYear(now: date("2026-11-30 23:59"), calendar: chicago) == nil)
    #expect(YearCardDisplay.targetYear(now: date("2026-12-01 00:00"), calendar: chicago) == 2026)
    #expect(YearCardDisplay.targetYear(now: date("2027-01-31 23:59"), calendar: chicago) == 2026)
    #expect(YearCardDisplay.targetYear(now: date("2027-02-01 00:00"), calendar: chicago) == nil)
    #expect(YearCardDisplay.targetYear(now: date("2027-12-01 00:00"), calendar: chicago) == 2027)
}

@Test func theYearIsCutInThePhonesTimeZone() {
    // 23:30 on Dec 31 in Chicago is already 2027 in UTC.
    let late = trip("2026-12-31", lat: 40).with(date: date("2026-12-31 23:30"))
    #expect(YearCardDisplay.yearTrips([late], year: 2026, calendar: chicago).count == 1)
    var utc = Calendar(identifier: .gregorian)
    utc.timeZone = TimeZone(identifier: "UTC")!
    #expect(YearCardDisplay.yearTrips([late], year: 2026, calendar: utc).isEmpty)
}

@Test func offeredOnlyInTheSeasonWithThreeTrips() {
    let three = [trip("2026-11-24"), trip("2026-12-02"), trip("2026-12-09")]
    #expect(card(three).offered)
    #expect(!card(Array(three.prefix(2))).offered)
    #expect(!card(three, now: "2026-11-20 12:00").offered)
    #expect(card(three, now: "2027-01-15 12:00").offered)
    // A trip from another year doesn't count.
    #expect(!card([trip("2025-12-30"), trip("2026-12-02"), trip("2026-12-09")]).offered)
}

@Test func yearZeroMeansThisSeason() {
    let three = [trip("2026-11-24"), trip("2026-12-02"), trip("2026-12-09")]
    #expect(card(three, year: 0).year == 2026)
    let closed = card(three, year: 0, now: "2026-06-10 12:00")
    #expect(closed.year == 0)
    #expect(!closed.offered)
    #expect(closed.tripCount == 0)
}

@Test func offeredYearFromDatesAlone() {
    let dates = [date("2026-11-24 08:00"), date("2026-12-02 08:00"), date("2026-12-09 08:00")]
    #expect(YearCardDisplay.offeredYear(tripDates: dates, now: date("2026-12-18 12:00"), calendar: chicago) == 2026)
    #expect(YearCardDisplay.offeredYear(tripDates: Array(dates.prefix(2)), now: date("2026-12-18 12:00"), calendar: chicago) == nil)
    #expect(YearCardDisplay.offeredYear(tripDates: dates, now: date("2026-10-18 12:00"), calendar: chicago) == nil)
}

@Test func numbersComeFromTheBusiestAreaOfTheYear() {
    // Mostly Europe in earlier years, but 2026 is mostly America: the card shows America.
    let old = (0..<6).map { _ in trip("2025-05-01", lat: 48, lon: 2) }
    let year = [trip("2026-11-24"), trip("2026-12-02"), trip("2026-12-09"), trip("2026-12-10", lat: 48, lon: 2)]
    let c = card(old + year)
    #expect(c.tripCount == 3)
    #expect(c.distance == 900)
    #expect(c.since == date("2026-11-24 12:00"))
}

@Test func theTopRoadNeedsTwoTrips() {
    #expect(card([trip("2026-11-24", road: "80"), trip("2026-12-02", road: "15"), trip("2026-12-09", road: nil)]).topRoad == nil)
    let c = card([trip("2026-11-24", road: "80"), trip("2026-12-02", road: "80"), trip("2026-12-09", road: "15")])
    #expect(c.topRoad?.name == "I-80")
    #expect(c.topRoad?.trips == 2)
}

@Test func theMapStartsOffForRegularLanesAndFewPlaces() {
    #expect(!YearCardDisplay.defaultShowMap(placeCount: 2, topRoadTrips: 1, tripCount: 6))
    #expect(!YearCardDisplay.defaultShowMap(placeCount: 3, topRoadTrips: 5, tripCount: 6))
    #expect(YearCardDisplay.defaultShowMap(placeCount: 3, topRoadTrips: 4, tripCount: 6))
    #expect(YearCardDisplay.defaultShowMap(placeCount: 6, topRoadTrips: 6, tripCount: 12))
    let wide = [trip("2026-11-24", road: "80", regions: ["US-UT", "US-NV"]), trip("2026-12-02", road: "15", regions: ["US-CA"]),
                trip("2026-12-09", road: "70", regions: ["US-CO"])]
    #expect(card(wide).defaultShowMap)
    let lane = [trip("2026-11-24", road: "35", regions: ["US-TX", "US-OK"]), trip("2026-12-02", road: "35", regions: ["US-TX"]),
                trip("2026-12-09", road: "35", regions: ["US-KS"])]
    #expect(!card(lane).defaultShowMap)
}

@Test func theHighestPointIsNamedOrHighEnough() {
    #expect(YearCardDisplay.highestPoint([]) == nil)
    #expect(YearCardDisplay.highestPoint([RoutePoint(latitude: 40, longitude: -100, altitude: nil)]) == nil)
    #expect(YearCardDisplay.highestPoint([RoutePoint(latitude: 40, longitude: -100, altitude: 900)]) == nil)
    #expect(YearCardDisplay.highestPoint([RoutePoint(latitude: 40, longitude: -100, altitude: 1_000.4)])
        == .init(altitudeMeters: 1_000, name: nil))
    let donner = RoutePoint(latitude: 39.34, longitude: -120.34, altitude: 2_200)
    let low = RoutePoint(latitude: 41, longitude: -100, altitude: 1_500)
    #expect(YearCardDisplay.highestPoint([low, donner]) == .init(altitudeMeters: 2_200, name: "Donner Summit"))
    // A named pass counts even when it is low.
    let snoqualmie = RoutePoint(latitude: 47.42, longitude: -121.41, altitude: 800)
    #expect(YearCardDisplay.highestPoint([snoqualmie])?.name == "Snoqualmie Pass")
    let c = card([trip("2026-11-24", summit: low), trip("2026-12-02", summit: donner), trip("2026-12-09")])
    #expect(c.highestPoint?.name == "Donner Summit")
}

@Test func heatTripCarriesTheSummit() throws {
    var t = Trip(createdAt: date("2026-12-02 08:00"), status: .completed)
    t.route = ProcessedRoute(segments: [RouteSegment(points: [RoutePoint(latitude: 39, longitude: -120), RoutePoint(latitude: 39.1, longitude: -120.1)])],
                             summit: RoutePoint(latitude: 39.34, longitude: -120.34, altitude: 2_200))
    #expect(HeatTripInfo(t)?.summit?.altitude == 2_200)
}

private extension HeatTripInfo {
    func with(date: Date) -> HeatTripInfo {
        var copy = self
        copy.date = date
        return copy
    }
}
