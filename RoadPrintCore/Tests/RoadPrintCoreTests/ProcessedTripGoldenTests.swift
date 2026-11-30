import Foundation
import Testing
@testable import RoadPrintCore

// The whole pipeline on one fixture, as an export: cleaning, places, trim (its offset comes from the
// fixed UUID), main road, simplification and the JSON encoding. Byte-exact: this is the export
// contract every platform must meet (docs/designs/android-phase0-spike.md).

@Test func processedI80ExportMatchesGolden() throws {
    let points = try Fixtures.points("i80-slc-sac")
    let trip = Trip(id: UUID(uuidString: "6F9619FF-8B86-D011-B42D-00C04FC964FF")!, createdAt: points[0].timestamp,
                    status: .recording, points: points, endedAt: points[points.count - 1].timestamp)
    var processed = TripProcessor(placeIndex: try PlaceIndex.bundled(), roadIndex: try RoadIndex.bundled()).process(trip)
    processed.updatedAt = processed.createdAt   // already equal today; keeps the golden stable if processing ever bumps updatedAt
    try GoldenFiles.compareBytes(ExportJSON.encoder().encode(processed), name: "processed-trip-i80-golden.json")
}
