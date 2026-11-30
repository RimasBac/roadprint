import Foundation

/// `TripStore` over a folder: one `<uuid>.json` file per trip in the export format (`ExportJSON`,
/// docs/data-format.md). Used by the Android app (docs/designs/android-app-0.1.md). Foundation only,
/// so it is tested on Linux. Writes are atomic (temp file, then rename). File names are trip IDs,
/// so the folder can't hold two records for one trip and `deduplicate` has nothing to do.
public actor FileTripStore: TripStore {
    public let directory: URL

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

    public func save(_ trip: Trip) throws {
        try ExportJSON.encoder().encode(trip).write(to: url(for: trip.id), options: .atomic)
    }

    public func trip(id: UUID) -> Trip? {
        read(url(for: id))
    }

    /// Newest first. Files that can't be read (partial, newer schema, not a trip) are skipped.
    public func allTrips() throws -> [Trip] {
        let names = try FileManager.default.contentsOfDirectory(atPath: directory.path)
        return names.filter { $0.hasSuffix(".json") }
            .compactMap { read(directory.appendingPathComponent($0)) }
            .sorted { $0.createdAt > $1.createdAt }
    }

    public func activeTrip() throws -> Trip? {
        try allTrips().first { $0.status == .recording }
    }

    public func append(_ points: [TrackPoint], toTripWithID id: UUID, updatedAt: Date) throws {
        guard var trip = trip(id: id) else { throw TripStoreError.tripNotFound(id) }
        trip.points.append(contentsOf: points)
        trip.updatedAt = updatedAt
        try save(trip)
    }

    public func delete(id: UUID) throws {
        let file = url(for: id)
        if FileManager.default.fileExists(atPath: file.path) {
            try FileManager.default.removeItem(at: file)
        }
    }
}
