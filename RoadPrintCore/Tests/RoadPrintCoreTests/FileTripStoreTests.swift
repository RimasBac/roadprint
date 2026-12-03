import Foundation
import Testing
@testable import RoadPrintCore

// FileTripStore (Android app 0.1). Whole-second dates: the export format keeps milliseconds.

private func tempFolder() throws -> URL {
    let url = FileManager.default.temporaryDirectory.appendingPathComponent("fts-" + UUID().uuidString, isDirectory: true)
    try FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
    return url
}

private let fsT0 = Date(timeIntervalSince1970: 1_780_000_000)

private func point(_ i: Int) -> TrackPoint {
    TrackPoint(latitude: 47 + Double(i) * 0.001, longitude: 11, altitude: 600, timestamp: fsT0.addingTimeInterval(Double(i) * 10),
               horizontalAccuracy: 5)
}

@Test func fileStoreRoundTripsATrip() async throws {
    let store = try FileTripStore(directory: tempFolder())
    let trip = Trip(createdAt: fsT0, status: .recording, points: [point(0), point(1)])
    try await store.save(trip)
    let loaded = try #require(await store.trip(id: trip.id))
    #expect(loaded.id == trip.id)
    #expect(loaded.points == trip.points)
    #expect(loaded.createdAt == trip.createdAt)
    #expect(loaded.status == .recording)
}

@Test func fileStoreListsNewestFirstAndFindsTheActiveTrip() async throws {
    let store = try FileTripStore(directory: tempFolder())
    let old = Trip(createdAt: fsT0, status: .completed, endedAt: fsT0.addingTimeInterval(60))
    let new = Trip(createdAt: fsT0.addingTimeInterval(3600), status: .recording)
    try await store.save(old)
    try await store.save(new)
    #expect(try await store.allTrips().map(\.id) == [new.id, old.id])
    #expect(try await store.activeTrip()?.id == new.id)
}

@Test func fileStoreAppendsPointsAndBumpsUpdatedAt() async throws {
    let store = try FileTripStore(directory: tempFolder())
    let trip = Trip(createdAt: fsT0, status: .recording, points: [point(0)])
    try await store.save(trip)
    let later = fsT0.addingTimeInterval(120)
    try await store.append([point(1), point(2)], toTripWithID: trip.id, updatedAt: later)
    try await store.flush()
    let loaded = try #require(await store.trip(id: trip.id))
    #expect(loaded.points.count == 3)
    #expect(loaded.updatedAt == later)
}

@Test func fileStoreAppendToAMissingTripThrows() async throws {
    let store = try FileTripStore(directory: tempFolder())
    let id = UUID()
    await #expect(throws: TripStoreError.tripNotFound(id)) {
        try await store.append([point(0)], toTripWithID: id, updatedAt: fsT0)
    }
}

@Test func fileStoreDeletesAndSkipsUnreadableFiles() async throws {
    let folder = try tempFolder()
    let store = try FileTripStore(directory: folder)
    let trip = Trip(createdAt: fsT0, status: .completed, endedAt: fsT0)
    try await store.save(trip)
    try Data("not json".utf8).write(to: folder.appendingPathComponent("broken.json"))
    #expect(try await store.allTrips().map(\.id) == [trip.id])
    try await store.delete(id: trip.id)
    #expect(try await store.allTrips().isEmpty)
    try await store.delete(id: trip.id)   // deleting twice is fine
}

@Test func fileStorePersistsAcrossInstances() async throws {
    let folder = try tempFolder()
    let trip = Trip(createdAt: fsT0, status: .recording, points: [point(0)])
    try await FileTripStore(directory: folder).save(trip)
    let reopened = try FileTripStore(directory: folder)
    #expect(try await reopened.activeTrip()?.id == trip.id)
}

@Test func recorderRunsOverTheFileStore() async throws {
    let store = try FileTripStore(directory: tempFolder())
    let recorder = TripRecorder(store: store, clock: { fsT0 })
    let started = try await recorder.start()
    try await recorder.record([point(0), point(1), point(2)])
    let ended = try await recorder.end(at: fsT0.addingTimeInterval(30))
    #expect(ended.id == started.id)
    #expect(ended.status != .recording)
    #expect(try await store.activeTrip()?.id == nil)
    #expect(try await store.trip(id: started.id)?.points.count == 3)
}

@Test func fileStoreBuffersAppendsUntilFlush() async throws {
    let folder = try tempFolder()
    let store = try FileTripStore(directory: folder)
    let trip = Trip(createdAt: fsT0, status: .recording)
    try await store.save(trip)
    try await store.append([point(0), point(1)], toTripWithID: trip.id, updatedAt: fsT0.addingTimeInterval(1))
    // Reads include buffered points; the file doesn't have them yet.
    #expect(try await store.trip(id: trip.id)?.points.count == 2)
    #expect(try await FileTripStore(directory: folder).trip(id: trip.id)?.points.count == 0)
    try await store.flush()
    #expect(try await FileTripStore(directory: folder).trip(id: trip.id)?.points.count == 2)
}

@Test func fileStoreWritesAfterTwentyPointsOrThirtySeconds() async throws {
    let folder = try tempFolder()
    let store = try FileTripStore(directory: folder)
    let trip = Trip(createdAt: fsT0, status: .recording)
    try await store.save(trip)
    try await store.append((0..<20).map(point), toTripWithID: trip.id, updatedAt: fsT0)
    #expect(try await FileTripStore(directory: folder).trip(id: trip.id)?.points.count == 20)
    try await store.append([point(20)], toTripWithID: trip.id, updatedAt: fsT0.addingTimeInterval(1))
    try await store.append([point(21)], toTripWithID: trip.id, updatedAt: fsT0.addingTimeInterval(31))
    #expect(try await FileTripStore(directory: folder).trip(id: trip.id)?.points.count == 22)
}
