import Foundation
import RoadPrintCore

/// The app's words for the Print card (iOS PrintCardContent.input), formatted and localized by the app.
public struct PrintCardStrings: Decodable, Sendable {
    public var from: String
    public var to: String
    public var date: String
    public var wordmark: String
    public var startLabel: String
    public var endLabel: String
    public var distanceValue: String
    public var distanceUnit: String
    /// Up to three [label, value] pairs.
    public var stats: [[String]]
    public var elevationKicker: String
    public var summitLabel: String
    public var signAspect: Double?
}

extension AndroidCore {
    /// The Print card laid out by the core (`PrintCard.layout`, full layout) for `ink` ("light"/"dark"), from the
    /// trip's share summary and the app's `strings`. `measurer` measures with the app's fonts. → the shapes in draw
    /// order, the glow runs, the elevation fill and the colours and shadow recipe, all in export pixels (1080 × 1920).
    /// `hiddenBlocks`: the parts switched off in Details (`PrintBlock` raw values: header, route, elevation, stats).
    public func printLayout(id: String, strings: Data, ink: String, hiddenBlocks: [String], hiddenStats: [String],
                            timeZone: String, measurer: some CardTextMeasuring) throws -> Data {
        let trip = try trip(id)
        let zone = TimeZone(identifier: timeZone) ?? TimeZone(identifier: "UTC")!
        guard let summary = TripShareSummary.make(from: trip, options: ShareOptions(includeRoute: true, timeZone: zone)) else {
            throw AndroidCoreError.badInput("trip not processed")
        }
        let s = try JSONDecoder().decode(PrintCardStrings.self, from: strings)
        let printInk = PrintInk(rawValue: ink) ?? .light
        let input = PrintCardInput(
            from: s.from, to: s.to, date: s.date, wordmark: s.wordmark, startLabel: s.startLabel, endLabel: s.endLabel,
            route: summary.route, hideRoute: summary.route?.isEmpty ?? true,
            placeCenters: [summary.start, summary.end].compactMap { $0.map { GeoPoint(latitude: $0.centerLatitude, longitude: $0.centerLongitude) } },
            distanceValue: s.distanceValue, distanceUnit: s.distanceUnit,
            stats: s.stats.filter { $0.count == 2 && !hiddenStats.contains($0[0]) }.map { (label: $0[0], value: $0[1]) },
            elevationKicker: s.elevationKicker, summitLabel: s.summitLabel, signAspect: s.signAspect)
        let layout = PrintCard.layout(input, ink: printInk, mode: .full,
                                      arrangement: PrintArrangement(hidden: Set(hiddenBlocks.compactMap(PrintBlock.init(rawValue:)))),
                                      measurer: measurer)
        return try JSONSerialization.data(withJSONObject: Self.encode(layout))
    }

    static func encode(_ layout: PrintCardLayout) -> [String: Any] {
        func pts(_ run: [CardPoint]) -> [Double] { run.flatMap { [$0.x, $0.y] } }
        func style(_ s: CardTextStyle) -> [String: Any] { ["family": s.family, "weight": s.weight, "size": s.size, "tracking": s.tracking] }
        let art: [[String: Any]] = layout.art.map { shape in
            switch shape {
            case .text(let t):
                return ["type": "text", "string": t.string, "style": style(t.style), "x": t.x, "baseline": t.baseline,
                        "anchor": t.anchor.rawValue, "paint": t.paint.rawValue, "opacity": t.opacity]
            case .stroke(_, let runs, let width, let paint, let opacity, let dash, _):
                var o: [String: Any] = ["type": "stroke", "runs": runs.map(pts), "width": width, "paint": paint.rawValue, "opacity": opacity]
                if let dash { o["dash"] = dash }
                return o
            case .fillCircle(_, let c, let r, let paint, let opacity, _):
                return ["type": "fillCircle", "x": c.x, "y": c.y, "radius": r, "paint": paint.rawValue, "opacity": opacity]
            case .strokeCircle(_, let c, let r, let width, let paint, let opacity, let dash, _):
                var o: [String: Any] = ["type": "strokeCircle", "x": c.x, "y": c.y, "radius": r, "width": width, "paint": paint.rawValue, "opacity": opacity]
                if let dash { o["dash"] = dash }
                return o
            case .dot(_, let c, let r, let fill, let stroke, let width, let opacity, _):
                return ["type": "dot", "x": c.x, "y": c.y, "radius": r, "fill": fill.rawValue, "stroke": stroke.rawValue,
                        "strokeWidth": width, "strokeOpacity": opacity]
            case .arrow(let points, let width, let paint, _):
                return ["type": "arrow", "points": pts(points), "width": width, "paint": paint.rawValue]
            case .sign(let rect, _):
                return ["type": "sign", "minX": rect.minX, "minY": rect.minY, "maxX": rect.maxX, "maxY": rect.maxY]
            }
        }
        let ink = layout.ink
        let sh = PrintCard.shadow(for: ink)
        var colors: [String: String] = [:]
        for paint in [PrintPaint.text, .muted, .accent, .route, .casing, .gap, .ink] { colors[paint.rawValue] = PrintCard.color(paint, ink: ink) }
        var out: [String: Any] = [
            "ink": ink.rawValue, "art": art, "glow": layout.glow.map(pts), "colors": colors,
            "exportWidth": CardTokens.Print.Export.width,
            "shadow": ["color": sh.color, "opacity": sh.opacity, "blur": sh.blur, "offsetY": sh.offsetY, "tightOpacity": sh.tightOpacity,
                       "tightBlur": sh.tightBlur, "tightOffsetY": sh.tightOffsetY, "tightSpread": sh.tightSpread],
            "glowStyle": ["width": CardTokens.Print.Route.Glow.width, "opacity": CardTokens.Print.Route.Glow.opacity,
                          "blur": CardTokens.Print.Route.Glow.blur],
            "fillTopOpacity": ink == .dark ? CardTokens.Print.InkDark.Elevation.fillTopOpacity : CardTokens.Print.Elevation.fillTopOpacity,
            "fillBottomOpacity": CardTokens.Print.Elevation.fillBottomOpacity,
        ]
        if let fill = layout.elevationFill { out["elevationFill"] = ["runs": fill.runs.map(pts), "top": fill.top, "bottom": fill.bottom] }
        return out
    }
}
