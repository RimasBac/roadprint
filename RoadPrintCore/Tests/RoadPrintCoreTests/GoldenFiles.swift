import Foundation
import Testing

/// Committed goldens shared by every platform that runs the core: Linux CI, the Android emulator
/// and phone (docs/designs/android-phase0-spike.md), and a future Kotlin port. The reference is
/// x86_64 Linux, Swift 6.2.4, debug (`.github/workflows/core-goldens.yml`).
///
/// With `GOLDEN_OUTPUT_DIR` set, each comparison first writes its candidate there (the same pattern
/// as `MAP_SCENE_OUTPUT_DIR` in MapSceneTests). Review candidates and commit them by hand; CI never
/// updates a golden.
enum GoldenFiles {
    static let outputDirectory = ProcessInfo.processInfo.environment["GOLDEN_OUTPUT_DIR"]

    static func load(_ name: String) throws -> Data {
        guard let url = Bundle.module.url(forResource: name, withExtension: nil, subdirectory: "Fixtures") else {
            throw Fixtures.Missing(name: name)
        }
        return try Data(contentsOf: url)
    }

    static func writeCandidate(_ data: Data, name: String) throws {
        guard let directory = outputDirectory else { return }
        let folder = URL(fileURLWithPath: directory, isDirectory: true)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        try data.write(to: folder.appendingPathComponent(name))
    }

    /// Byte-for-byte equality, for outputs that are a data contract (exports).
    static func compareBytes(_ actual: Data, name: String,
                             sourceLocation: SourceLocation = #_sourceLocation) throws {
        try writeCandidate(actual, name: name)
        let expected = try load(name)
        guard actual != expected else { return }
        let a = [UInt8](actual), e = [UInt8](expected)
        let i = (0..<min(a.count, e.count)).first { a[$0] != e[$0] } ?? min(a.count, e.count)
        let got = i < a.count ? String(a[i]) : "end", want = i < e.count ? String(e[i]) : "end"
        Issue.record("\(name): first difference at byte \(i): \(got) vs \(want); lengths \(a.count) vs \(e.count)",
                     sourceLocation: sourceLocation)
    }

    /// A coarse picture of an RGBA image: per cell, the floor-mean of R, G and B (alpha ignored).
    /// Cells are row-major (r outer, c inner), so `rgb.count == rows * cols * 3`.
    struct Thumbnail: Codable, Equatable {
        var width: Int
        var height: Int
        var cols: Int
        var rows: Int
        var rgb: [Int]

        static func make(rgba: [UInt8], width: Int, height: Int, cols: Int = 32) -> Thumbnail {
            let rows = max(1, Int((Double(cols) * Double(height) / Double(width)).rounded()))
            var rgb: [Int] = []
            rgb.reserveCapacity(rows * cols * 3)
            for r in 0..<rows {
                let y0 = r * height / rows, y1 = (r + 1) * height / rows
                for c in 0..<cols {
                    let x0 = c * width / cols, x1 = (c + 1) * width / cols
                    var sum = [0, 0, 0]
                    for y in y0..<y1 {
                        for x in x0..<x1 {
                            let o = (y * width + x) * 4
                            sum[0] += Int(rgba[o]); sum[1] += Int(rgba[o + 1]); sum[2] += Int(rgba[o + 2])
                        }
                    }
                    let n = max(1, (y1 - y0) * (x1 - x0))
                    rgb += sum.map { $0 / n }
                }
            }
            return Thumbnail(width: width, height: height, cols: cols, rows: rows, rgb: rgb)
        }
    }

    /// Equal size and grid, and every channel value within `tolerance`: rasters may differ in the
    /// last bits between CPUs and C libraries without looking different.
    static func compareThumbnail(_ thumb: Thumbnail, name: String, tolerance: Int = 2,
                                 sourceLocation: SourceLocation = #_sourceLocation) throws {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        try writeCandidate(encoder.encode(thumb), name: name)
        let expected = try JSONDecoder().decode(Thumbnail.self, from: load(name))
        #expect(thumb.width == expected.width, sourceLocation: sourceLocation)
        #expect(thumb.height == expected.height, sourceLocation: sourceLocation)
        #expect(thumb.cols == expected.cols, sourceLocation: sourceLocation)
        #expect(thumb.rows == expected.rows, sourceLocation: sourceLocation)
        guard thumb.rgb.count == expected.rgb.count else {
            Issue.record("\(name): \(thumb.rgb.count) values vs \(expected.rgb.count)", sourceLocation: sourceLocation)
            return
        }
        let off = zip(thumb.rgb, expected.rgb).enumerated().filter { abs($0.element.0 - $0.element.1) > tolerance }
        if let first = off.first {
            Issue.record("\(name): \(off.count) values out of tolerance, first at index \(first.offset): \(first.element.0) vs \(first.element.1)",
                         sourceLocation: sourceLocation)
        }
    }
}
