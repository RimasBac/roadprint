import Foundation
import Testing
import RoadPrintCore
@testable import AndroidCore

// The Terrain card facade (TerrainCardFacade.swift) on Linux: the plan from the share summary, the tile packing the
// app uses over JNI, and a render from synthetic tiles. No network: flat synthetic Terrarium tiles stand in for AWS.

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

/// The I-80 fixture imported into a fresh core: → (core, trip ID).
private func importedTrip() throws -> (AndroidCore, String) {
    let folder = FileManager.default.temporaryDirectory.appendingPathComponent("terrain-" + UUID().uuidString).path
    let core = AndroidCore()
    _ = try core.open(directory: folder, places: resource("places.rpgeo"), roads: resource("roads.rpgeo"), areas: resource("areas.rppl"))
    let ids = try #require(try JSONSerialization.jsonObject(with: core.importFile(gpx(), fileName: "i80.gpx")) as? [String: Any])["ids"]
    return (core, try #require((ids as? [String])?.first))
}

private struct FixedMeasurer: CardTextMeasuring {
    func ink(_ text: String, style: CardTextStyle) -> CardInkBox {
        CardInkBox(x: 0, width: Double(text.count) * style.size * 0.55, top: -style.size * 0.72, bottom: 0)
    }
}

/// A flat Terrarium tile at `metres` (R × 256 + G + B ÷ 256 − 32768).
private func flatTile(_ metres: Int) -> TerrainTile {
    let v = metres + 32768
    let px: [UInt8] = [UInt8(v / 256), UInt8(v % 256), 0]
    return TerrainTile(width: 256, height: 256, bytesPerPixel: 3, pixels: Array((0..<(256 * 256)).map { _ in px }.joined()))
}

/// Green land everywhere, 1° per pixel.
private let landCover = TerrainLandCover(width: 360, height: 180, rgb: Array(repeating: [UInt8(96), 124, 70], count: 360 * 180).flatMap { $0 })

private let strings = #"{"date":"Wednesday, November 4, 2026","from":"Utah","to":"California","number":"649","unit":"miles","chips":["10h 22m","3 states"],"summitKicker":"Highest recorded point","summitValue":"7,238 ft","summitName":null}"#

private func split(_ packed: Data) throws -> ([String: Any], Data) {
    let b = [UInt8](packed.prefix(4))
    let n = Int(UInt32(b[0]) | UInt32(b[1]) << 8 | UInt32(b[2]) << 16 | UInt32(b[3]) << 24)
    let json = try #require(try JSONSerialization.jsonObject(with: packed.subdata(in: 4..<(4 + n))) as? [String: Any])
    return (json, packed.subdata(in: (4 + n)..<packed.count))
}

@Suite(.serialized) struct TerrainFacadeTests {
    @Test func planListsOnlyTilesForTheArea() async throws {
        let plan = try await onPlainThread { () throws -> Data in
            let (core, id) = try importedTrip()
            return try core.terrainPlan(id: id, timeZone: "UTC")
        }
        let o = try #require(try JSONSerialization.jsonObject(with: plan) as? [String: Any])
        #expect(o["mode"] as? String == "route")
        let zoom = try #require(o["zoom"] as? Int)
        #expect((6...11).contains(zoom))
        let tiles = try #require(o["tiles"] as? [[Int]])
        #expect(!tiles.isEmpty && tiles.count <= TerrainCard.maxTiles)
        #expect(tiles.allSatisfy { $0.count == 3 && $0[0] == zoom })
        // Nothing but tile coordinates goes to the network (ADR 0006).
        #expect(Set(o.keys) == ["mode", "zoom", "tiles"])
    }

    @Test func tilesRoundTripThroughThePackedFormat() throws {
        let tiles = [TerrainTileID(z: 7, x: 20, y: 48): flatTile(1500), TerrainTileID(z: 7, x: 21, y: 48): flatTile(10)]
        let back = try AndroidCore.unpackTiles(AndroidCore.packTiles(tiles))
        #expect(back.count == 2)
        #expect(back[TerrainTileID(z: 7, x: 20, y: 48)]?.pixels == tiles[TerrainTileID(z: 7, x: 20, y: 48)]?.pixels)
        #expect(throws: AndroidCore.AndroidCoreError.self) { try AndroidCore.unpackTiles(Data([1, 2, 3])) }
    }

    @Test func renderReturnsReliefRibbonAndType() async throws {
        let packed = try await onPlainThread { () throws -> Data in
            let (core, id) = try importedTrip()
            let plan = try #require(try JSONSerialization.jsonObject(with: core.terrainPlan(id: id, timeZone: "UTC")) as? [String: Any])
            let ids = try #require(plan["tiles"] as? [[Int]]).map { TerrainTileID(z: $0[0], x: $0[1], y: $0[2]) }
            let tiles = Dictionary(uniqueKeysWithValues: ids.map { ($0, flatTile(1500)) })
            return try core.terrainRender(id: id, timeZone: "UTC", strings: Data(strings.utf8), tiles: AndroidCore.packTiles(tiles),
                                          landCover: landCover, measurer: FixedMeasurer())
        }
        let (o, rgba) = try split(packed)
        let w = try #require(o["width"] as? Int), h = try #require(o["height"] as? Int)
        #expect(w == 1080 && h == 1920)
        #expect(rgba.count == w * h * 4)
        #expect(rgba[3] == 255)
        let ribbon = try #require(o["ribbon"] as? [String: Any])
        #expect(!((ribbon["visible"] as? [[Double]]) ?? []).isEmpty)
        #expect((ribbon["ends"] as? [[Double]])?.count == 2)
        let text = try #require(o["text"] as? [String: Any])
        #expect(text["title"] as? [String] == ["UTAH → CALIFORNIA"])
        #expect(text["unit"] as? String == "MILES")
        #expect(text["number"] as? String == "649")
        #expect(text["chips"] as? [String] == ["10h 22m", "3 states"])
        let tokens = try #require(o["tokens"] as? [String: Any])
        #expect(((tokens["ribbon"] as? [String: Any])?["glow"] as? [[String: Any]])?.count == CardTokens.Terrain.Ribbon.glow.count)
        #expect((tokens["type"] as? [String: Any])?["title"] != nil)
        if let summit = o["summit"] as? [String: Any] {
            #expect((summit["lines"] as? [String])?.first == "HIGHEST RECORDED POINT")
        }
    }

    @Test func renderRefusesMissingTiles() async throws {
        let failed = try await onPlainThread { () throws -> Bool in
            let (core, id) = try importedTrip()
            do {
                _ = try core.terrainRender(id: id, timeZone: "UTC", strings: Data(strings.utf8), tiles: Data(), landCover: landCover,
                                           measurer: FixedMeasurer())
                return false
            } catch AndroidCore.AndroidCoreError.badInput("missing tiles") {
                return true
            }
        }
        #expect(failed)
    }

    @Test func runsSplitVisibleHiddenAndGaps() {
        func p(_ x: Double, gap: Bool = false, hidden: Bool = false, alt: Double? = 100) -> TerrainRibbonPoint {
            TerrainRibbonPoint(position: CardPoint(x: x, y: 0), gap: gap, hidden: hidden, elevation: alt)
        }
        // 0–1–2 visible, 2–3 hidden, a recording gap before 4, 5 has no altitude (skipped), so 4 → 6 is a gap link.
        let runs = AndroidCore.terrainRuns([p(0), p(1), p(2), p(3, hidden: true), p(4, gap: true), p(5, gap: true, alt: nil), p(6)])
        #expect(runs.visible.map { $0.map(\.x) } == [[0, 1, 2]])
        #expect(runs.hidden.map { $0.map(\.x) } == [[2, 3]])
        #expect(runs.gaps.map { $0.map(\.x) } == [[3, 4], [4, 6]])
    }
}
