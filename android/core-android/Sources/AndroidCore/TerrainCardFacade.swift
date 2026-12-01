import Foundation
import RoadPrintCore

// The Terrain share card (Pro; docs/android/PARITY_SPEC.md §9d, ADR 0006) for the Android app. Same pipeline as
// iOS TerrainCardPipeline: plan from the trip's share summary (AGENTS.md §7b.3), the app fetches the tiles, then
// the core renders the relief and lays out the overlays. The app draws only what comes back.

/// The app's words for the Terrain card (iOS TerrainCardContent), formatted and localized by the app.
public struct TerrainCardStrings: Decodable, Sendable {
    /// "Wednesday, November 4, 2026".
    public var date: String
    public var from: String
    public var to: String
    public var number: String
    public var unit: String
    public var chips: [String]
    /// "Highest recorded point".
    public var summitKicker: String
    public var summitValue: String?
    public var summitName: String?
}

extension AndroidCore {
    /// What the Terrain card needs from the network: `{"mode": "route"|"flat", "zoom": n, "tiles": [[z, x, y], …]}`.
    /// Only tile coordinates for the card's area (ADR 0006): never the route. Throws `badInput("no route")` when the
    /// trip has nothing to frame.
    public func terrainPlan(id: String, timeZone: String) throws -> Data {
        let (request, plan) = try terrainRequest(id: id, timeZone: timeZone)
        return try JSONSerialization.data(withJSONObject: [
            "mode": request.mode.rawValue, "zoom": plan.zoom, "tiles": plan.tiles.map { [$0.z, $0.x, $0.y] },
        ])
    }

    /// Renders the Terrain card from the fetched `tiles` (packed as `packTiles` writes them, every tile of the plan)
    /// and the bundled land cover. → a UInt32 (little-endian) JSON length, the JSON layout, then the relief as RGBA
    /// (width × height × 4, row 0 at the top). The JSON holds the ribbon runs, the summit label, the type already
    /// cased as drawn, and the `CardTokens.Terrain` values the app draws with, all in export pixels (1080 × 1920).
    public func terrainRender(id: String, timeZone: String, strings: Data, tiles: Data, landCover: TerrainLandCover,
                              measurer: some CardTextMeasuring) throws -> Data {
        let (request, plan) = try terrainRequest(id: id, timeZone: timeZone)
        let s = try JSONDecoder().decode(TerrainCardStrings.self, from: strings)
        let decoded = try Self.unpackTiles(tiles)
        guard plan.tiles.allSatisfy({ decoded[$0] != nil }) else { throw AndroidCoreError.badInput("missing tiles") }
        guard landCover.width > 0, landCover.height > 0, landCover.rgb.count >= landCover.width * landCover.height * 3 else {
            throw AndroidCoreError.badInput("land cover")
        }
        let render = TerrainCard.render(request, plan: plan, tiles: decoded, landCover: landCover)
        let layout = Self.terrainLayout(render, request: request, strings: s, measurer: measurer)
        let json = try JSONSerialization.data(withJSONObject: layout)
        var out = Data(capacity: 4 + json.count + render.rgba.count)
        let n = UInt32(json.count)
        out.append(contentsOf: [UInt8(n & 0xff), UInt8((n >> 8) & 0xff), UInt8((n >> 16) & 0xff), UInt8(n >> 24)])
        out.append(json)
        out.append(contentsOf: render.rgba)
        return out
    }

    /// The request and plan, from the share summary only (iOS TerrainCardPipeline.prepare).
    private func terrainRequest(id: String, timeZone: String) throws -> (TerrainRequest, TerrainPlan) {
        let trip = try trip(id)
        let zone = TimeZone(identifier: timeZone) ?? TimeZone(identifier: "UTC")!
        guard let summary = TripShareSummary.make(from: trip, options: ShareOptions(includeRoute: true, timeZone: zone)) else {
            throw AndroidCoreError.badInput("trip not processed")
        }
        let route = summary.route ?? []
        let hasAltitude = route.contains { $0.points.contains { $0.altitude != nil } }
        let request = TerrainRequest(mode: hasAltitude ? .route : .flat, route: route, places: [])
        guard let plan = TerrainCard.plan(request) else { throw AndroidCoreError.badInput("no route") }
        return (request, plan)
    }

    // MARK: - tiles over JNI

    /// Tiles as one byte array: per tile six little-endian Int32 (z, x, y, width, height, bytesPerPixel), then the
    /// pixels. The app writes the same format from its decoded PNGs.
    public static func packTiles(_ tiles: [TerrainTileID: TerrainTile]) -> Data {
        var out = Data()
        for (id, t) in tiles.sorted(by: { ($0.key.z, $0.key.x, $0.key.y) < ($1.key.z, $1.key.x, $1.key.y) }) {
            for v in [id.z, id.x, id.y, t.width, t.height, t.bytesPerPixel] {
                let u = UInt32(truncatingIfNeeded: v)
                out.append(contentsOf: [UInt8(u & 0xff), UInt8((u >> 8) & 0xff), UInt8((u >> 16) & 0xff), UInt8(u >> 24)])
            }
            out.append(contentsOf: t.pixels)
        }
        return out
    }

    public static func unpackTiles(_ data: Data) throws -> [TerrainTileID: TerrainTile] {
        let bytes = [UInt8](data)
        var out: [TerrainTileID: TerrainTile] = [:]
        var i = 0
        func int() throws -> Int {
            guard i + 4 <= bytes.count else { throw AndroidCoreError.badInput("tiles") }
            let u = UInt32(bytes[i]) | UInt32(bytes[i + 1]) << 8 | UInt32(bytes[i + 2]) << 16 | UInt32(bytes[i + 3]) << 24
            i += 4
            return Int(Int32(bitPattern: u))
        }
        while i < bytes.count {
            let z = try int(), x = try int(), y = try int(), w = try int(), h = try int(), bpp = try int()
            guard (1...4096).contains(w), (1...4096).contains(h), bpp == 3 || bpp == 4, w * h * bpp <= bytes.count - i else {
                throw AndroidCoreError.badInput("tiles")
            }
            let n = w * h * bpp
            out[TerrainTileID(z: z, x: x, y: y)] = TerrainTile(width: w, height: h, bytesPerPixel: bpp, pixels: Array(bytes[i..<(i + n)]))
            i += n
        }
        return out
    }

    // MARK: - layout

    /// The ribbon's runs from the core's points (iOS TerrainCardArt.runs): a point is on the ribbon unless it is a
    /// gap with no altitude. Two consecutive on-ribbon points are joined by a solid line (or the x-ray dash when the
    /// second is hidden), unless the second starts a gap or points were skipped between them: then a straight dotted
    /// link joins them.
    static func terrainRuns(_ points: [TerrainRibbonPoint]) -> (visible: [[CardPoint]], hidden: [[CardPoint]], gaps: [[CardPoint]]) {
        var visible: [[CardPoint]] = [], hidden: [[CardPoint]] = [], gaps: [[CardPoint]] = []
        var current: [CardPoint] = [], currentHidden = false
        func flush() {
            if current.count > 1 { if currentHidden { hidden.append(current) } else { visible.append(current) } }
            current = []
        }
        var previous: (index: Int, point: TerrainRibbonPoint)?
        for (index, point) in points.enumerated() where !(point.gap && point.elevation == nil) {
            defer { previous = (index, point) }
            guard let prev = previous else { continue }
            let (pi, a) = prev
            if pi == index - 1, !point.gap {
                if current.isEmpty || currentHidden != point.hidden {
                    flush()
                    current = [a.position]
                    currentHidden = point.hidden
                }
                current.append(point.position)
            } else {
                flush()
                gaps.append([a.position, point.position])
            }
        }
        flush()
        return (visible, hidden, gaps)
    }

    static func terrainLayout(_ render: TerrainRender, request: TerrainRequest, strings s: TerrainCardStrings,
                              measurer: some CardTextMeasuring) -> [String: Any] {
        typealias T = CardTokens.Terrain
        func pts(_ run: [CardPoint]) -> [Double] { run.flatMap { [$0.x, $0.y] } }
        func cased(_ token: CardTypeToken, _ text: String) -> String { token.uppercase ? CardText.uppercased(text) : text }

        // One line "A → B" if it fits the width as drawn, otherwise "A" and "→ B" (iOS TerrainCardPipeline.content).
        let one = "\(s.from) → \(s.to)"
        let width = T.Export.width - 2 * T.SafeArea.side
        let fits = measurer.ink(CardText.uppercased(one), style: CardTextStyle(T.Typography.title)).width <= width
        let titleLines = (fits ? [one] : [s.from, "→ \(s.to)"]).prefix(Int(T.Layout.titleMaxLines)).map { cased(T.Typography.title, $0) }

        let (visible, hidden, gaps) = terrainRuns(render.ribbon)
        let valid = render.ribbon.filter { !($0.gap && $0.elevation == nil) }
        let ends = [valid.first, valid.last].compactMap { $0.map { [$0.position.x, $0.position.y] } }

        var out: [String: Any] = [
            "width": render.width, "height": render.height, "zoom": render.zoom, "mode": request.mode.rawValue,
            "ribbon": ["visible": visible.map(pts), "hidden": hidden.map(pts), "gaps": gaps.map(pts), "ends": ends],
            "places": render.places.map { [$0.x, $0.y] },
            "text": [
                "kicker": cased(T.Typography.kicker, s.date),
                "title": titleLines,
                "number": cased(T.Typography.number, s.number),
                "unit": cased(T.Typography.unit, s.unit),
                "chips": s.chips.map { cased(T.Typography.chip, $0) },
            ] as [String: Any],
            "tokens": terrainTokens(),
        ]
        if request.mode == .route, let value = s.summitValue,
           let label = TerrainCard.summitLabel(render: render, kicker: CardText.uppercased(s.summitKicker), value: value,
                                               name: s.summitName, measurer: measurer) {
            var lines = [cased(T.Typography.summitKicker, s.summitKicker), cased(T.Typography.summitValue, value)]
            if let name = s.summitName { lines.append(cased(T.Typography.summitName, name)) }
            out["summit"] = ["marker": [label.marker.x, label.marker.y], "leaderEnd": [label.leaderEnd.x, label.leaderEnd.y],
                             "x": label.x, "baselines": label.baselines, "lines": lines] as [String: Any]
        }
        return out
    }

    /// The `CardTokens.Terrain` values the app draws the overlays with (Design/tokens.json, AGENTS.md §7.6).
    static func terrainTokens() -> [String: Any] {
        typealias T = CardTokens.Terrain
        typealias R = CardTokens.Terrain.Ribbon
        func type(_ t: CardTypeToken) -> [String: Any] {
            ["family": t.family, "weight": t.weight, "size": t.size, "tracking": t.tracking, "color": t.color]
        }
        func stroke(_ color: String, _ opacity: Double, _ width: Double, _ dash: [Double]? = nil) -> [String: Any] {
            var o: [String: Any] = ["color": color, "opacity": opacity, "width": width]
            if let dash { o["dash"] = dash }
            return o
        }
        return [
            "background": CardTokens.Color.background,
            "exportWidth": T.Export.width, "exportHeight": T.Export.height,
            "side": T.SafeArea.side,
            "scrim": ["topTo": T.Scrim.Top.to, "topOpacity": T.Scrim.Top.opacity,
                      "bottomFrom": T.Scrim.Bottom.from, "bottomOpacity": T.Scrim.Bottom.opacity],
            "ribbon": [
                "line": stroke(R.color, 1, R.width),
                "casing": stroke(R.Casing.color, R.Casing.opacity, R.Casing.width),
                "glow": R.glow.map { ["color": $0.color, "opacity": $0.opacity, "width": $0.width, "radius": $0.radius] },
                "occluded": stroke(R.Occluded.color, R.Occluded.opacity, R.Occluded.width, R.Occluded.dash.dashArray),
                "gap": stroke(R.Gap.color, R.Gap.opacity, R.Gap.width, R.Gap.dash.dashArray),
                "shadow": stroke(R.Shadow.color, R.Shadow.opacity, R.Shadow.width).merging(["blur": R.Shadow.blur]) { $1 },
                "lift": R.lift,
                "endpoint": ["radius": R.Endpoint.radius, "stroke": R.Endpoint.stroke, "color": R.Endpoint.color,
                             "fillOpacity": R.Endpoint.fillOpacity],
            ] as [String: Any],
            "summit": [
                "markerRadius": T.Summit.Marker.radius, "markerRing": T.Summit.Marker.ring, "markerFill": T.Summit.Marker.fill,
                "leader": stroke(T.Summit.Leader.color, T.Summit.Leader.opacity, T.Summit.Leader.width),
            ] as [String: Any],
            "textShadow": ["color": T.TextShadow.color, "opacity": T.TextShadow.opacity, "spread": T.TextShadow.spread,
                           "blur": T.TextShadow.blur],
            "chip": ["fill": T.Chip.fill, "stroke": T.Chip.stroke, "strokeWidth": T.Chip.strokeWidth],
            "layout": [
                "kickerBaseline": T.Layout.kickerBaseline, "titleBaseline": T.Layout.titleBaseline,
                "titleLineHeight": T.Layout.titleLineHeight, "numberBaseline": T.Layout.numberBaseline,
                "unitGap": T.Layout.unitGap, "chipTop": T.Layout.chipTop, "chipHeight": T.Layout.chipHeight,
                "chipGap": T.Layout.chipGap, "chipPaddingX": T.Layout.chipPaddingX, "chipRadius": T.Layout.chipRadius,
                "roadSignSize": T.Layout.roadSignSize,
            ],
            "type": [
                "kicker": type(T.Typography.kicker), "title": type(T.Typography.title), "number": type(T.Typography.number),
                "unit": type(T.Typography.unit), "chip": type(T.Typography.chip), "summitKicker": type(T.Typography.summitKicker),
                "summitValue": type(T.Typography.summitValue), "summitName": type(T.Typography.summitName),
            ],
        ]
    }
}
