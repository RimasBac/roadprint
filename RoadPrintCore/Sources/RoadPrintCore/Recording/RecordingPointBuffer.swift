import Foundation

/// The compact JSON array for a recording checkpoint. Only append to bytes we encoded
/// ourselves. After a restart or an external edit, the store decodes the saved points first.
public struct RecordingPointBuffer: Sendable {
    public private(set) var data = Data("[]".utf8)

    public init() {}

    /// Keep SwiftData's numeric dates on iOS and the export format's ISO dates on Android.
    public mutating func append(_ points: [TrackPoint], encoder: JSONEncoder) throws {
        guard !points.isEmpty else { return }
        let batch = try encoder.encode(points)
        if data.count == 2 {
            data = batch
        } else {
            // Replace the previous ']' and the new '[' with one comma.
            data.removeLast()
            data.append(0x2C)
            data.append(contentsOf: batch.dropFirst())
        }
    }
}
