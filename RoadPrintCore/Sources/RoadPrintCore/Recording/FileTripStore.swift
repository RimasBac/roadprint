import Foundation

/// `TripStore` over a folder: one `<uuid>.json` file per trip in the export format (`ExportJSON`,
/// docs/data-format.md). Used by the Android app (docs/designs/android-app-0.1.md). Foundation only,
/// so it is tested on Linux. Writes are atomic (temp file, then rename). File names are trip IDs,
/// so the folder can't hold two records for one trip and `deduplicate` has nothing to do.
///
/// Appended points are buffered like iOS `SwiftDataTripStore`: written after `flushPoints` points or
/// `flushInterval` seconds, and by `flush()` (call it on End and when the app backgrounds). Reads
/// include buffered points, so `TripRecorder` sees every point it recorded.
public actor FileTripStore: TripStore {
    public let directory: URL
    public static let flushPoints = 20
    public static let flushInterval: TimeInterval = 30

    private struct Pending {
        var points: [TrackPoint]
        var updatedAt: Date
        var since: Date
    }
    private var pending: [UUID: Pending] = [:]

    public init(directory: URL) throws {
        self.directory = directory
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
    }

    private func url(for id: UUID) -> URL {
        directory.appendingPathComponent(id.uuidString.lowercased() + ".json")
    }

    private func read(_ url: URL) -> Trip? {
        guard let data = try? Data(contentsOf: url) else { return nil }
        return try? ExportJSON.decoder().decode(Trip.self, from: data)
    }

    private func write(_ trip: Trip) throws {
        try ExportJSON.encoder().encode(trip).write(to: url(for: trip.id), options: .atomic)
    }

    /// The stored trip with its buffered points added.
    private func merged(_ trip: Trip) -> Trip {
        guard let p = pending[trip.id] else { return trip }
        var trip = trip
        trip.points.append(contentsOf: p.points)
        trip.updatedAt = p.updatedAt
        return trip
    }

    /// Saving a whole trip replaces anything buffered for it.
    public func save(_ trip: Trip) throws {
        pending[trip.id] = nil
        try write(trip)
    }

    public func trip(id: UUID) -> Trip? {
        read(url(for: id)).map(merged)
    }

    /// Newest first. Files that can't be read (partial, newer schema, not a trip) are skipped.
    public func allTrips() throws -> [Trip] {
        let names = try FileManager.default.contentsOfDirectory(atPath: directory.path)
        return names.filter { $0.hasSuffix(".json") }
            .compactMap { read(directory.appendingPathComponent($0)).map(merged) }
            .sorted { $0.createdAt > $1.createdAt }
    }

    public func activeTrip() throws -> Trip? {
        try allTrips().first { $0.status == .recording }
    }

    public func append(_ points: [TrackPoint], toTripWithID id: UUID, updatedAt: Date) throws {
        guard FileManager.default.fileExists(atPath: url(for: id).path) else { throw TripStoreError.tripNotFound(id) }
        var p = pending[id] ?? Pending(points: [], updatedAt: updatedAt, since: updatedAt)
        p.points.append(contentsOf: points)
        p.updatedAt = updatedAt
        pending[id] = p
        if p.points.count >= Self.flushPoints || updatedAt.timeIntervalSince(p.since) >= Self.flushInterval {
            try flushTrip(id)
        }
    }

    // async: in async code Swift would otherwise pick TripStore's empty default `flush() async`.
    public func flush() async throws {
        for id in pending.keys { try flushTrip(id) }
    }

    private func flushTrip(_ id: UUID) throws {
        guard let stored = read(url(for: id)) else { pending[id] = nil; throw TripStoreError.tripNotFound(id) }
        try save(merged(stored))
    }

    public func delete(id: UUID) throws {
        pending[id] = nil
        let file = url(for: id)
        if FileManager.default.fileExists(atPath: file.path) {
            try FileManager.default.removeItem(at: file)
        }
    }
}
