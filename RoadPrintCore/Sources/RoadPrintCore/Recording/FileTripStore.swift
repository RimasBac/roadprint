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

    // Keep only the most recent recording. File equality protects against a different
    // store replacing the trip between checkpoints. All writes are still atomic.
    private struct Checkpoint {
        var metadata: Trip
        var points: RecordingPointBuffer
        var file: Data
    }
    private var checkpoint: Checkpoint?
    private let recordingEncoder: JSONEncoder = {
        let encoder = ExportJSON.encoder()
        encoder.outputFormatting.remove(.prettyPrinted)
        return encoder
    }()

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
        try write(trip)
        pending[trip.id] = nil
        if checkpoint?.metadata.id == trip.id { checkpoint = nil }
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
        guard let batch = pending[id] else { return }
        let url = url(for: id)
        let stored = try Data(contentsOf: url)
        var next: Checkpoint
        if let checkpoint, checkpoint.metadata.id == id, checkpoint.file == stored {
            next = checkpoint
        } else {
            var trip = try ExportJSON.decoder().decode(Trip.self, from: stored)
            guard trip.id == id else { throw TripStoreError.tripNotFound(id) }
            guard trip.status == .recording, trip.route == nil else {
                try save(merged(trip))
                return
            }
            var points = RecordingPointBuffer()
            try points.append(trip.points, encoder: recordingEncoder)
            trip.points = []
            next = Checkpoint(metadata: trip, points: points, file: stored)
        }
        next.metadata.updatedAt = batch.updatedAt
        try next.points.append(batch.points, encoder: recordingEncoder)

        // Fill the empty points array in freshly encoded metadata. Never splice into
        // arbitrary file contents. Fall back to Codable if the encoder layout changes.
        var file = try recordingEncoder.encode(next.metadata)
        guard let key = file.range(of: Data("\"points\":[]".utf8)) else {
            try save(merged(ExportJSON.decoder().decode(Trip.self, from: stored)))
            return
        }
        file.replaceSubrange((key.upperBound - 2)..<key.upperBound, with: next.points.data)
        try file.write(to: url, options: .atomic)
        next.file = file
        checkpoint = next
        pending[id] = nil
    }

    public func delete(id: UUID) throws {
        pending[id] = nil
        if checkpoint?.metadata.id == id { checkpoint = nil }
        let file = url(for: id)
        if FileManager.default.fileExists(atPath: file.path) {
            try FileManager.default.removeItem(at: file)
        }
    }
}
