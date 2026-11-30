import Foundation
import RoadPrintCore

/// Plain Swift calls the Android spike makes: bytes in, bytes or values out. No JNI here, so the
/// same code could run on any platform (docs/designs/android-phase0-spike.md, item 14).
public enum SpikeFacade {
    public enum SpikeError: Error, CustomStringConvertible {
        case emptyGPX, noTerrainPlan
        public var description: String {
            switch self {
            case .emptyGPX: "GPX has no points"
            case .noTerrainPlan: "terrain plan is nil"
            }
        }
    }

    public struct Indexes: Sendable {
        public let places: PlaceIndex
        public let roads: RoadIndex
        /// Only timed while loading: TripProcessor doesn't use it.
        public let areas: AreaNamer
    }

    public struct BrennerJob: Sendable {
        public let request: TerrainRequest
        public let plan: TerrainPlan
        public let tiles: [TerrainTileID: TerrainTile]
        public let landCover: TerrainLandCover
    }

    /// Fixes the privacy-trim offset, so the export is deterministic. Same as ProcessedTripGoldenTests.
    public static let tripID = UUID(uuidString: "6F9619FF-8B86-D011-B42D-00C04FC964FF")!

    public static func loadIndexes(places: Data, roads: Data, areas: Data) throws -> Indexes {
        Indexes(places: try PlaceIndex(data: places), roads: try RoadIndex(data: roads), areas: try AreaNamer(data: areas))
    }

    /// The same steps as `processedI80ExportMatchesGolden`, with the indexes passed in.
    public static func processGPX(_ gpx: Data, indexes: Indexes) throws -> Data {
        let points = try GPXReader.parse(gpx)
        guard let first = points.first, let last = points.last else { throw SpikeError.emptyGPX }
        let trip = Trip(id: tripID, createdAt: first.timestamp, status: .recording, points: points, endedAt: last.timestamp)
        var processed = TripProcessor(placeIndex: indexes.places, roadIndex: indexes.roads).process(trip)
        processed.updatedAt = processed.createdAt
        return try ExportJSON.encoder().encode(processed)
    }

    // MARK: - Brenner terrain
    // Must stay equal to `brennerRoute` and `brennerRelief` in RoadPrintCoreTests/TerrainCardTests.swift.

    private static let brennerPoints: [(Double, Double)] = [
        (47.21, 11.40), (47.10, 11.45), (47.00, 11.51), (46.90, 11.45),
        (46.80, 11.57), (46.71, 11.65), (46.60, 11.55), (46.55, 11.40),
    ]

    private struct Bump {
        var amp: Double, lat: Double, latSigma: Double, lon: Double, lonSigma: Double
        static func g(_ x: Double, _ c: Double, _ s: Double) -> Double { s == 0 ? 1 : exp(-0.5 * (x - c) * (x - c) / (s * s)) }
    }

    private static let brennerBumps: [Bump] = [
        Bump(amp: 600, lat: 0, latSigma: 0, lon: 0, lonSigma: 0),                // a flat 600 m base
        Bump(amp: 2400, lat: 47.0, latSigma: 0.08, lon: 11.5, lonSigma: 0.5),    // an east–west ridge at 47.0° N
        Bump(amp: 1500, lat: 46.75, latSigma: 0.06, lon: 11.75, lonSigma: 0.06), // a peak beside the road
    ]

    /// Copy of `SyntheticRelief.tile(_:)` in TerrainCardTests.swift: Terrarium RGB from summed bumps.
    private static func tile(_ id: TerrainTileID, bumps: [Bump]) -> TerrainTile {
        let n: Double = Double(1 << id.z) * 256
        var lons = [Double](repeating: 0, count: 256), lats = lons
        for i in 0..<256 {
            let fx: Double = (Double(id.x * 256 + i) + 0.5) / n
            lons[i] = fx * 360 - 180
            let fy: Double = (Double(id.y * 256 + i) + 0.5) / n
            lats[i] = atan(sinh(Double.pi * (1 - 2 * fy))) * 180 / Double.pi
        }
        let cols: [[Double]] = bumps.map { b in lons.map { Bump.g($0, b.lon, b.lonSigma) } }
        var px = [UInt8](repeating: 0, count: 256 * 256 * 3)
        for r in 0..<256 {
            let rowTerms: [Double] = bumps.map { $0.amp * Bump.g(lats[r], $0.lat, $0.latSigma) }
            for c in 0..<256 {
                var h = 0.0
                for t in bumps.indices { h += rowTerms[t] * cols[t][c] }
                let v = max(h + 32768, 0)
                let o = (r * 256 + c) * 3
                px[o] = UInt8(min(Int(v / 256), 255))
                px[o + 1] = UInt8(Int(v) % 256)
                px[o + 2] = UInt8(Int((v - v.rounded(.down)) * 256))
            }
        }
        return TerrainTile(width: 256, height: 256, bytesPerPixel: 3, pixels: px)
    }

    /// Request, plan, tiles and land cover, built once outside the timed render.
    public static func prepareBrenner() throws -> BrennerJob {
        let segment = RouteSegment(points: brennerPoints.map { RoutePoint(latitude: $0.0, longitude: $0.1, altitude: 1000) })
        let request = TerrainRequest(mode: .route, route: [segment], places: [])
        guard let plan = TerrainCard.plan(request) else { throw SpikeError.noTerrainPlan }
        let tiles = Dictionary(uniqueKeysWithValues: plan.tiles.map { ($0, tile($0, bumps: brennerBumps)) })
        let w = 360, h = 180
        var rgb = [UInt8](repeating: 0, count: w * h * 3)
        for o in stride(from: 0, to: rgb.count, by: 3) { rgb[o] = 96; rgb[o + 1] = 124; rgb[o + 2] = 70 }
        return BrennerJob(request: request, plan: plan, tiles: tiles, landCover: TerrainLandCover(width: w, height: h, rgb: rgb))
    }

    public static func render(_ job: BrennerJob) -> TerrainRender {
        TerrainCard.render(job.request, plan: job.plan, tiles: job.tiles, landCover: job.landCover)
    }
}
