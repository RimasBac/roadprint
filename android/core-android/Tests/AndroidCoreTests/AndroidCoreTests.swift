import Foundation
import Testing
import RoadPrintCore
@testable import AndroidCore

// AndroidCore on Linux (docs/designs/android-app-0.1.md, item 7). Every call runs on a plain Thread,
// as the app makes them from Kotlin threads: blocking a Swift concurrency thread could starve the pool.

private let repo = URL(fileURLWithPath: #filePath)
    .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    .deletingLastPathComponent().deletingLastPathComponent()
private func resource(_ name: String) throws -> Data {
    try Data(contentsOf: repo.appendingPathComponent("RoadPrintCore/Sources/RoadPrintCore/Resources/\(name)"))
}
private func gpx() throws -> Data {
    try Data(contentsOf: repo.appendingPathComponent("RoadPrintCore/Tests/RoadPrintCoreTests/Fixtures/i80-slc-sac.gpx"))
}

private func onPlainThread<T: Sendable>(_ body: @escaping @Sendable () throws -> T) async throws -> T {
    try await withCheckedThrowingContinuation { continuation in
        Thread { continuation.resume(with: Result { try body() }) }.start()
    }
}

private func openCore(_ folder: String) throws -> AndroidCore {
    let core = AndroidCore()
    _ = try core.open(directory: folder, places: resource("places.rpgeo"), roads: resource("roads.rpgeo"), areas: resource("areas.rppl"))
    return core
}

private func tempFolder() -> String {
    FileManager.default.temporaryDirectory.appendingPathComponent("ac-" + UUID().uuidString).path
}

private func object(_ data: Data) throws -> [String: Any] {
    try #require(try JSONSerialization.jsonObject(with: data) as? [String: Any])
}

/// The I-80 fixture as Kotlin would send it, shifted to start `offset` seconds after `start`
/// (fix spacing kept, so speeds stay real).
private func fixes(after start: Date, offset: TimeInterval = 1) throws -> (Data, Int64) {
    let points = try GPXReader.parse(gpx())
    let shift = start.timeIntervalSince(points[0].timestamp) + offset
    let items: [[String: Any]] = points.map { p in
        var item: [String: Any] = ["lat": p.latitude, "lon": p.longitude, "hAcc": p.horizontalAccuracy,
                                   "t": Int64((p.timestamp.timeIntervalSince1970 + shift) * 1000)]
        if let alt = p.altitude { item["alt"] = alt }
        return item
    }
    let lastMs = Int64((points[points.count - 1].timestamp.timeIntervalSince1970 + shift) * 1000)
    return (try JSONSerialization.data(withJSONObject: items), lastMs)
}

private func ms(_ data: Data) throws -> Double {
    try #require(try object(data)["startedAtMs"] as? NSNumber).doubleValue
}

// Threads return raw results; every #expect runs in the async test body, where Swift Testing
// knows the current test.
@Suite(.serialized) struct AndroidCoreTests {
    struct Recorded: Sendable { var accepted: Int; var recording: Data; var after: Data; var id: Data; var list: Data; var km: Data; var mi: Data }

    @Test func recordEndListAndDetail() async throws {
        let folder = tempFolder()
        let r = try await onPlainThread { () throws -> Recorded in
            let core = try openCore(folder)
            let (batch, lastMs) = try fixes(after: Date(timeIntervalSince1970: try ms(core.start()) / 1000))
            let accepted = try core.addFixes(batch)
            let recording = try core.recording()
            let idData = try core.end(atMs: lastMs)
            let id = try #require(try object(idData)["id"] as? String)
            return Recorded(accepted: accepted, recording: recording, after: try core.recording(), id: idData,
                            list: try core.list(unit: "km"),
                            km: try core.detail(id: id, unit: "km", width: 390, height: 460),
                            mi: try core.detail(id: id, unit: "mi", width: 390, height: 460))
        }
        #expect(r.accepted == 1045)
        #expect(try object(r.recording)["points"] as? Int == 1045)
        #expect(try object(r.after).isEmpty)
        let id = try object(r.id)["id"] as? String
        let rows = try #require(try JSONSerialization.jsonObject(with: r.list) as? [[String: Any]])
        #expect(rows.count == 1)
        #expect((rows.first?["id"] as? String)?.lowercased() == id)

        let km = try object(r.km)
        let distance = try #require(km["distance"] as? Double)
        #expect(distance > 1000 && distance < 1060)
        #expect(km["places"] as? [String] == ["Utah", "Nevada", "California"])
        #expect((km["mainRoad"] as? [String: Any])?["ref"] as? String == "80")
        #expect(km["scene"] is [String: Any])
        #expect(km["altitudeUnit"] as? String == "meter")
        #expect(km["placesNoun"] as? String == "states")
        let mi = try object(r.mi)
        #expect(abs(try #require(mi["distance"] as? Double) - distance / 1.609344) <= 1)
        #expect(mi["altitudeUnit"] as? String == "foot")
    }

    @Test func importGPXThenDelete() async throws {
        let folder = tempFolder()
        let (detail, listAfter) = try await onPlainThread { () throws -> (Data, Data) in
            let core = try openCore(folder)
            let id = try #require((try object(core.importFile(gpx(), fileName: "i80.gpx"))["ids"] as? [String])?.first)
            let detail = try core.detail(id: id, unit: "km", width: 390, height: 460)
            try core.delete(id: id)
            return (detail, try core.list(unit: "km"))
        }
        #expect(try object(detail)["status"] as? String == "completed")
        #expect((try JSONSerialization.jsonObject(with: listAfter) as? [Any])?.isEmpty == true)
    }

    @Test func fixesFromBeforeTheSessionAreDropped() async throws {
        let folder = tempFolder()
        let accepted = try await onPlainThread { () throws -> Int in
            let core = try openCore(folder)
            let (old, _) = try fixes(after: Date(timeIntervalSince1970: try ms(core.start()) / 1000), offset: -86_400 * 30)
            return try core.addFixes(old)
        }
        #expect(accepted == 0)
    }

    @Test func aSecondCoreResumesTheRecording() async throws {
        let folder = tempFolder()
        let (startedID, resumed, acceptedAfterResume) = try await onPlainThread { () throws -> (String?, Data, Int) in
            let first = try openCore(folder)
            let started = try first.start()
            let (batch, lastMs) = try fixes(after: Date(timeIntervalSince1970: try ms(started) / 1000))
            _ = try first.addFixes(batch)
            let second = try openCore(folder)   // the app was killed and relaunched
            let resumed = try second.recording()
            let (more, _) = try fixes(after: Date(timeIntervalSince1970: Double(lastMs) / 1000), offset: 60)
            let accepted = try second.addFixes(more)
            _ = try second.end(atMs: lastMs)
            return (try object(started)["id"] as? String, resumed, accepted)
        }
        #expect(try object(resumed)["id"] as? String == startedID)
        #expect(acceptedAfterResume == 1045)
    }

    @Test func callsBeforeOpenThrow() async throws {
        let error = try await onPlainThread { () -> String? in
            do { _ = try AndroidCore().start(); return nil } catch { return String(describing: error) }
        }
        #expect(error == "core not opened")
    }

    @Test func unitsAreChecked() {
        #expect(throws: AndroidCore.AndroidCoreError.badInput("unit must be km or mi")) { try AndroidCore.unit("ft") }
    }
}

@Test func defaultUnitFollowsTheRegion() {
    #expect(AndroidCore.defaultUnit(region: "US") == "mi")
    #expect(AndroidCore.defaultUnit(region: "LT") == "km")
    #expect(AndroidCore.defaultUnit(region: "") == "km")
}

@Suite(.serialized) struct YourDataTests {
    @Test func exportImportDeleteAll() async throws {
        let folder = tempFolder(), other = tempFolder()
        let (json, gpxData, preview, added, again, afterDelete) = try await onPlainThread { () throws -> (Data, Data, Data, Int, Data, Data) in
            let core = try openCore(folder)
            _ = try core.importFile(gpx(), fileName: "i80.gpx")
            let json = try core.exportJSON(appVersion: "0.1.0")
            let gpxData = try core.exportGPX()
            let fresh = try openCore(other)
            let preview = try fresh.importPreview(json, fileName: "RoadPrint.json")
            let added = try fresh.applyImport()
            let again = try fresh.importPreview(json, fileName: "RoadPrint.json")
            fresh.cancelImport()
            try fresh.deleteAll()
            return (json, gpxData, preview, added, again, try fresh.list(unit: "km"))
        }
        #expect(!json.isEmpty && !gpxData.isEmpty)
        #expect(try object(preview)["found"] as? Int == 1)
        #expect(try object(preview)["importCount"] as? Int == 1)
        #expect(added == 1)
        #expect(try object(again)["alreadyHere"] as? Int == 1)
        #expect((try JSONSerialization.jsonObject(with: afterDelete) as? [Any])?.isEmpty == true)
    }

    @Test func exportWithNoTripsThrows() async throws {
        let folder = tempFolder()
        let error = try await onPlainThread { () -> String? in
            do { _ = try openCore(folder).exportJSON(appVersion: "0.1.0"); return nil } catch { return String(describing: error) }
        }
        #expect(error == "bad input: no trips")
    }
}

@Suite(.serialized) struct ShareCardTests {
    @Test func nightHighwayCardFromTheFacade() async throws {
        let folder = tempFolder()
        let card = try await onPlainThread { () throws -> Data in
            let core = try openCore(folder)
            let id = try object(core.importFile(gpx(), fileName: "i80.gpx"))["ids"] as! [String]
            return try core.shareCard(id: id[0], unit: "mi", style: "nightHighway", areaFormat: "%s area", timeZone: "America/Denver")
        }
        let o = try object(card)
        #expect(o["style"] as? String == "nightHighway")
        #expect(o["scene"] is [String: Any])
        #expect((o["mapHeight"] as? Double ?? 0) > 300)
        #expect((o["startLabel"] as? String)?.hasSuffix(" area") == true)
        // The video's 150 frames (CardVideoPlan), the empty map and the finished card drawn once each.
        let video = try #require(o["video"] as? [String: Any])
        let frames = try #require(video["frames"] as? [[String: Any]])
        #expect(video["fps"] as? Int == 30 && frames.count == 150)
        #expect(frames.last?["progress"] as? Double == 1 && frames.last?["repeatsPrevious"] as? Bool == true)
    }
}

@Suite(.serialized) struct MyMapFacadeTests {
    @Test func proMapHasAHeatScene() async throws {
        let folder = tempFolder()
        let (pro, free) = try await onPlainThread { () throws -> (Data, Data) in
            let core = try openCore(folder)
            _ = try core.importFile(gpx(), fileName: "i80.gpx")
            return (try core.myMap(unit: "mi", filter: Data("{}".utf8), pro: true, width: 390, timeZone: "UTC"),
                    try core.myMap(unit: "mi", filter: Data(#"{"period":"allTime","road":"I-80"}"#.utf8), pro: false, width: 390, timeZone: "UTC"))
        }
        let p = try object(pro)
        #expect(p["state"] as? String == "map")
        #expect(p["heat"] is [String: Any])
        #expect(p["tripCount"] as? Int == 1)
        // Free drivers keep the last 30 days and no filters.
        let f = try object(free)
        #expect((f["filter"] as? [String: Any])?["period"] as? String == "last30Days")
        #expect((f["filter"] as? [String: Any])?["road"] == nil)
    }
}

private struct FixedMeasurer: CardTextMeasuring {
    func ink(_ text: String, style: CardTextStyle) -> CardInkBox {
        CardInkBox(x: 0, width: Double(text.count) * style.size * 0.55, top: -style.size * 0.72, bottom: 0)
    }
}

@Suite(.serialized) struct PrintCardFacadeTests {
    @Test func printLayoutHasArtAndColours() async throws {
        let folder = tempFolder()
        let layout = try await onPlainThread { () throws -> Data in
            let core = try openCore(folder)
            let id = (try object(core.importFile(gpx(), fileName: "i80.gpx"))["ids"] as! [String])[0]
            let strings = #"{"from":"Utah","to":"California","date":"Wednesday, November 4","wordmark":"RoadPrint","startLabel":"Salt Lake City area","endLabel":"Sacramento area","distanceValue":"649","distanceUnit":"MILES","stats":[["Moving time","10h 22m"],["states","3"]],"elevationKicker":"Elevation","summitLabel":"Highest point · 7,238 ft","signAspect":1.0}"#
            return try core.printLayout(id: id, strings: Data(strings.utf8), ink: "light", hideElevation: false, hiddenStats: ["states"],
                                        timeZone: "UTC", measurer: FixedMeasurer())
        }
        let o = try object(layout)
        let art = o["art"] as? [[String: Any]] ?? []
        #expect(art.contains { $0["type"] as? String == "text" })
        #expect(art.contains { $0["type"] as? String == "sign" })
        #expect(!art.contains { ($0["string"] as? String) == "STATES" })
        #expect((o["colors"] as? [String: String])?["route"] != nil)
    }
}

@Suite(.serialized) struct MyMapSmokeTripTests {
    /// The smoke test's drive: 25 fixes 110 m apart due north every 3 s, then the free map (last 30 days).
    @Test(.timeLimit(.minutes(1))) func shortStraightTripMap() async throws {
        let folder = tempFolder()
        let (map, card) = try await onPlainThread { () throws -> (Data, Data) in
            let core = try openCore(folder)
            let start = try object(core.start())["startedAtMs"] as! NSNumber
            let t0 = start.int64Value + 1000
            let fixes: [[String: Any]] = (0..<25).map { i in
                ["lat": 39.0 + Double(i) * 0.001, "lon": -120.0, "alt": 1500.0, "hAcc": 5.0, "t": t0 + Int64(i) * 3000]
            }
            _ = try core.addFixes(JSONSerialization.data(withJSONObject: fixes))
            _ = try core.end(atMs: t0 + 24 * 3000 + 1000)
            return (try core.myMap(unit: "mi", filter: Data("{}".utf8), pro: false, width: 411, timeZone: "UTC"),
                    try core.myMapCard(unit: "mi", filter: Data("{}".utf8), pro: false, timeZone: "UTC"))
        }
        #expect(map.count < 2_000_000)
        #expect(card.count < 2_000_000)
        // Linux has no GPS filter quirks of the emulator; the point is that the call stays small and fast.
        #expect(try object(map)["state"] is String)
    }
}
