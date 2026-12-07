import Foundation
import Testing
import RoadPrintCore
@testable import AndroidCore

// Contract fixtures (docs/adr/0009-shared-feature-architecture.md §3.1): every facade operation the Android app
// reads, on fixed inputs, compared with android/contract/fixtures/<name>.json. A change to a core display type
// shows up here, and the Android app's JVM test parses the same files, so both sides must agree.
// To accept a change: run with CONTRACT_OUTPUT_DIR=<dir>, review the files written there, copy them over.

private let repo = URL(fileURLWithPath: #filePath)
    .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    .deletingLastPathComponent().deletingLastPathComponent()
private let fixtures = repo.appendingPathComponent("android/contract/fixtures")
/// 2026-06-10 12:00 UTC: nine days after the I-80 sample, so the free My map still shows it.
private let fixedNow = Date(timeIntervalSince1970: 1_781_092_800)

private func file(_ path: String) throws -> Data { try Data(contentsOf: repo.appendingPathComponent(path)) }

private struct FixedAdvance: CardTextMeasuring {
    func ink(_ text: String, style: CardTextStyle) -> CardInkBox {
        CardInkBox(x: 0, width: Double(text.count) * style.size * 0.55, top: -style.size * 0.72, bottom: 0)
    }
}

/// Stable text for a JSON payload: keys sorted, IDs replaced by their order of appearance.
private func normalized(_ data: Data) throws -> String {
    let object = try JSONSerialization.jsonObject(with: data, options: [.fragmentsAllowed])
    let pretty = try JSONSerialization.data(withJSONObject: object, options: [.prettyPrinted, .sortedKeys, .fragmentsAllowed])
    var text = String(decoding: pretty, as: UTF8.self)
    let uuid = try NSRegularExpression(pattern: "[0-9A-Fa-f]{8}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{12}")
    var seen: [String: String] = [:]
    for match in uuid.matches(in: text, range: NSRange(text.startIndex..., in: text)).reversed() {
        let range = Range(match.range, in: text)!
        let key = text[range].lowercased()
        let name = seen[key] ?? "uuid-\(seen.count + 1)"
        seen[key] = name
        text.replaceSubrange(range, with: name)
    }
    // Numbering above runs from the end; renumber from the start so a new field doesn't renumber the rest.
    var order: [String: String] = [:]
    let placeholder = try NSRegularExpression(pattern: "uuid-[0-9]+")
    var out = ""
    var last = text.startIndex
    for match in placeholder.matches(in: text, range: NSRange(text.startIndex..., in: text)) {
        let range = Range(match.range, in: text)!
        let old = String(text[range])
        let new = order[old] ?? "<id-\(order.count + 1)>"
        order[old] = new
        out += text[last..<range.lowerBound] + new
        last = range.upperBound
    }
    return out + text[last...] + "\n"
}

private func onPlainThread<T: Sendable>(_ body: @escaping @Sendable () throws -> T) async throws -> T {
    try await withCheckedThrowingContinuation { continuation in
        Thread { continuation.resume(with: Result { try body() }) }.start()
    }
}

@Suite(.serialized) struct ContractFixtureTests {
    /// name → payload, produced on one plain thread as the app makes its calls.
    static func produce() throws -> [(String, Data)] {
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent("contract-" + UUID().uuidString).path
        // Fixed IDs too: the privacy trim (and so every route shape) depends on the trip's ID.
        let core = AndroidCore(clock: { fixedNow }, makeID: { UUID(uuidString: "6C0E4F9A-1B7D-4C8E-9A52-0D3F5E7A1B22")! })
        let res = "RoadPrintCore/Sources/RoadPrintCore/Resources/"
        var out: [(String, Data)] = []
        out.append(("open", try core.open(directory: folder, places: file(res + "places.rpgeo"), roads: file(res + "roads.rpgeo"),
                                          areas: file(res + "areas.rppl"))))
        let gpx = try file("RoadPrintCore/Tests/RoadPrintCoreTests/Fixtures/i80-slc-sac.gpx")
        let imported = try core.importFile(gpx, fileName: "i80-slc-sac.gpx")
        out.append(("importFile", imported))
        let id = ((try JSONSerialization.jsonObject(with: imported) as? [String: Any])?["ids"] as? [String])?.first ?? ""
        out.append(("recording.none", try core.recording()))
        out.append(("overview.mi", try core.overview(unit: "mi")))
        out.append(("list.km", try core.list(unit: "km")))
        out.append(("detail.mi", try core.detail(id: id, unit: "mi", width: 360, height: 240, areaFormat: "%s area")))
        for style in ["nightHighway", "roadAtlas", "print"] {
            out.append(("shareCard.\(style)", try core.shareCard(id: id, unit: "mi", style: style, areaFormat: "%s area", timeZone: "UTC")))
        }
        out.append(("myMap.free", try core.myMap(unit: "mi", filter: Data("{}".utf8), pro: false, width: 360, timeZone: "UTC")))
        out.append(("myMap.pro", try core.myMap(unit: "km", filter: Data(#"{"period":"allTime","road":"I-80"}"#.utf8), pro: true,
                                               width: 360, timeZone: "UTC")))
        out.append(("myMapCard.pro", try core.myMapCard(unit: "mi", filter: Data("{}".utf8), pro: true, timeZone: "UTC")))
        out.append(("yearCard.2026", try core.yearCard(unit: "mi", year: 2026, scene: true, timeZone: "UTC")))
        let strings = #"{"from":"Utah","to":"California","date":"Monday, June 1","wordmark":"RoadPrint","startLabel":"Salt Lake City area","endLabel":"Sacramento area","distanceValue":"644","distanceUnit":"MILES","stats":[["Moving time","10h 22m"],["states","3"]],"elevationKicker":"Elevation","summitLabel":"Highest point · 7,228 ft","signAspect":1.0}"#
        out.append(("printLayout.light", try core.printLayout(id: id, strings: Data(strings.utf8), ink: "light", hideElevation: false,
                                                              hiddenStats: [], timeZone: "UTC", measurer: FixedAdvance())))
        out.append(("terrainPlan", try core.terrainPlan(id: id, timeZone: "UTC")))
        out.append(("exportNames", try core.exportNames()))
        let archive = try core.exportJSON(appVersion: "0.3.0")
        out.append(("importPreview.same", try core.importPreview(archive, fileName: "RoadPrint.json")))
        core.cancelImport()
        return out
    }

    @Test func facadeOutputsMatchTheContract() async throws {
        let produced = try await onPlainThread { try ContractFixtureTests.produce().map { ($0.0, try normalized($0.1)) } }
        let outputDir = ProcessInfo.processInfo.environment["CONTRACT_OUTPUT_DIR"].map { URL(fileURLWithPath: $0) }
        if let outputDir { try FileManager.default.createDirectory(at: outputDir, withIntermediateDirectories: true) }
        var names: [String] = []
        for (name, text) in produced {
            names.append(name)
            try outputDir.map { try Data(text.utf8).write(to: $0.appendingPathComponent("\(name).json")) }
            let expected = try? String(contentsOf: fixtures.appendingPathComponent("\(name).json"), encoding: .utf8)
            #expect(expected == text, "contract fixture \(name).json differs; regenerate with CONTRACT_OUTPUT_DIR and review")
        }
        let operations = names.joined(separator: "\n") + "\n"
        try outputDir.map { try Data(operations.utf8).write(to: $0.appendingPathComponent("operations.txt")) }
        #expect((try? String(contentsOf: fixtures.appendingPathComponent("operations.txt"), encoding: .utf8)) == operations)
    }
}
