import Foundation

// The Night Highway and Road Atlas share cards as display values. Android draws them from `ShareCardDisplay`;
// iOS App/Share/ShareCard.swift takes its sizes (`ShareCardGeometry`), the elevation shape, the title and the
// place count from here, and still builds its chips and stats itself (AGENTS.md §7.9). Every value is made
// from a `TripShareSummary`, never from the trip (AGENTS.md §7b.3).

/// The card styles in the share sheet, in strip order.
public enum ShareCardStyleID: String, Sendable, Codable, CaseIterable {
    case nightHighway, roadAtlas, print, terrain

    public var isMapCard: Bool { self == .nightHighway || self == .roadAtlas }
}

/// Where a style draws its map, and how the map is laid out.
public struct ShareCardMapLayout: Sendable, Equatable {
    public var top: Double
    public var height: Double
    public var insets: ViewportInsets
    public var labels: MapLabelRules
}

/// Card sizes in points: 360 × 640, exported at ×3 (1080 × 1920 px). Text stays between 73.3 and 533.3 pt,
/// clear of the bars a Story or TikTok draws over the picture.
public enum ShareCardGeometry {
    public static let width = 360.0
    public static let height = 640.0
    public static let exportScale = 3.0
    public static let margin = 24.0
    public static let storySafeBottom = 533.33
    public static let signatureCenter = 516.67
    public static let signatureHeight = 22.0
    public static let fadeTop = 100.0
    public static let fadeBottom = 80.0
    public static let chipHeight = 24.0
    public static let ringRadius = 10.0
    /// How much lower the text sits when there is no elevation strip.
    public static let noElevationShift = 52.0
    public static let atlasNoElevationShift = 40.0

    /// Region codes never in a fade, 95 px from the route, 170 px apart.
    public static func cardLabels(height: Double, band: Bool) -> MapLabelRules {
        var rules = MapLabelRules()
        rules.summitWidth = 84
        rules.summitHeight = 20
        rules.summitGap = 8.7
        rules.summitRise = 4
        rules.summitOffsets = [0, 3, 6, 9, 12, 16, 20, 24, -20, -24]
        rules.summitRouteClearance = 3
        if band { rules.regionBand = (fadeTop + 13)...(height - fadeBottom + 20) }
        rules.regionRouteClearance = 31.7
        rules.regionSpacing = 39
        return rules
    }

    public static func map(_ style: ShareCardStyleID, hasElevation: Bool) -> ShareCardMapLayout {
        switch style {
        case .nightHighway, .print, .terrain:
            let height = 333.33 + (hasElevation ? 0 : noElevationShift)
            return ShareCardMapLayout(top: 0, height: height, insets: ViewportInsets(top: 94.7, left: 21.3, bottom: 84.6, right: 21.3),
                                      labels: cardLabels(height: height, band: true))
        case .roadAtlas:
            let height = 260 + (hasElevation ? 0 : atlasNoElevationShift)
            return ShareCardMapLayout(top: 133.33, height: height, insets: ViewportInsets(top: 30, left: 21, bottom: 30, right: 21),
                                      labels: cardLabels(height: height, band: false))
        }
    }

    /// How much lower the text block sits for this style.
    public static func shift(_ style: ShareCardStyleID, hasElevation: Bool) -> Double {
        if hasElevation { return 0 }
        return style == .roadAtlas ? atlasNoElevationShift : noElevationShift
    }
}

/// The trip's elevation as a shape: x is the share of the distance, y the share of the height (0 at the bottom).
public struct ShareCardElevationShape: Sendable, Codable, Equatable {
    public var series: [[CardPoint]]
    public var summit: CardPoint

    /// A nearly flat trip keeps a low line: the height is never stretched over less than this many feet or metres.
    public static let minimumSpan = 60.0

    public static func make(_ profile: ElevationProfile) -> ShareCardElevationShape? {
        let altitudes = profile.series.flatMap { $0.map(\.altitude) } + [profile.summit.altitude]
        guard let low = altitudes.min(), let high = altitudes.max(), profile.totalDistance > 0,
              profile.series.contains(where: { $0.count > 1 }) else { return nil }
        let span = max(high - low, minimumSpan), total = profile.totalDistance
        func point(_ s: ElevationProfile.Sample) -> CardPoint {
            CardPoint(x: min(max(s.distance / total, 0), 1), y: min(max((s.altitude - low) / span, 0), 1))
        }
        return ShareCardElevationShape(series: profile.series.map { $0.map(point) }, summit: point(profile.summit))
    }
}

/// Everything a map card shows, as values the app turns into text with its own strings.
/// What the share sheet's Details can switch off, the same list for Night Highway, Road Atlas and Print (board,
/// 2026-12-08): the elevation graph, the road sign, the moving time, the places count, the highest point and (Print
/// with a career) the career distance.
public enum ShareCardDetail: String, Sendable, Codable, CaseIterable {
    case elevation, road, duration, places, summit, career

    /// The Detail that hides this Night Highway chip.
    public static func of(_ chip: ShareCardDisplay.Chip) -> ShareCardDetail {
        switch chip {
        case .duration: .duration
        case .places: .places
        case .altitude: .summit
        }
    }

    /// The Detail that hides this Road Atlas stat; nil for the distance, which always shows.
    public static func of(_ stat: ShareCardDisplay.Stat) -> ShareCardDetail? {
        switch stat {
        case .distance: nil
        case .hours: .duration
        case .places: .places
        case .summit: .summit
        }
    }
}

public struct ShareCardDisplay: Sendable, Codable, Equatable {
    public enum Chip: String, Sendable, Codable { case duration, places, altitude }
    /// The Road Atlas stats, left to right.
    public enum Stat: String, Sendable, Codable { case distance, hours, places, summit }

    public var style: ShareCardStyleID
    public var unit: DistanceUnit
    /// The big number in the display unit: one decimal below 10, whole above (`DistanceUnit.displayValue`).
    public var distance: Double
    public var movingSeconds: Double
    /// "Utah → California": the first and last region, or the countries when there are two or more.
    public var title: String
    /// The trip's day in the phone's time zone; the cards print it as a UTC calendar date.
    public var day: ShareDay
    /// How many regions or countries, and the word key: countries, state(s), province(s), region(s).
    public var placeCount: Int?
    public var placeNoun: String?
    public var chips: [Chip]
    public var stats: [Stat]
    /// Region and country codes the trip crosses: their map labels are brighter.
    public var crossedCodes: [String]
    public var startLabel: String?
    public var endLabel: String?
    /// The highest point in feet (miles) or metres (km), whole.
    public var summitAltitude: Double?
    public var altitudeUnit: ProfileUnit
    public var mainRoad: MainRoad?
    public var mainRoadName: String?
    /// "Donner Summit" when the highest point is a known pass.
    public var summitName: String?
    public var shift: Double
    public var mapTop: Double
    public var mapHeight: Double
    public var scene: MapScene?
    public var elevation: ShareCardElevationShape?
    /// The Print card's two title names: first and last region (or country); one region gives the area names.
    public var printTitle: [String]
    /// The Print card shows the highest point only when the route has altitudes.
    public var routeHasAltitude: Bool
    /// Every frame of the card's video (Night Highway and Road Atlas with a map); nil for the others.
    public var video: CardVideoPlan?

    /// "Utah → California".
    public static func title(_ places: TripPlaces) -> String {
        let refs = places.regions.count >= 2 ? places.regions
            : places.countries.count >= 2 ? places.countries
            : places.regions.isEmpty ? places.countries : places.regions
        guard let first = refs.first?.name, let last = refs.last?.name else { return "" }
        return first == last ? first : "\(first) → \(last)"
    }

    /// (3, "states"): how many regions or countries the trip crosses, with its word key.
    public static func placeCount(_ places: TripPlaces) -> (count: Int, noun: String)? {
        if places.countries.count > 1 { return (places.countries.count, "countries") }
        guard let first = places.regions.first else { return nil }
        let count = places.regions.count, one = count == 1
        switch first.code.split(separator: "-").first.map(String.init) ?? "" {
        case "US", "AU": return (count, one ? "state" : "states")
        case "CA": return (count, one ? "province" : "provinces")
        default: return (count, one ? "region" : "regions")
        }
    }

    /// The Print card's two title names (iOS PrintCardContent.title uses this).
    public static func printTitle(_ places: TripPlaces, startLabel: String?, endLabel: String?) -> [String] {
        let refs = places.regions.count >= 2 ? places.regions
            : places.countries.count >= 2 ? places.countries
            : places.regions.isEmpty ? places.countries : places.regions
        if let first = refs.first?.name, let last = refs.last?.name, first != last { return [first, last] }
        return [startLabel ?? refs.first?.name ?? "", endLabel ?? refs.last?.name ?? ""]
    }

    /// The Details key that hides the road sign (`ShareCardDetail.road`).
    public static let roadDetail = ShareCardDetail.road.rawValue

    /// `hideElevation` and `hidden` are the share cards' Details (board, 2026-12-07/08), one set of `ShareCardDetail`
    /// raw values for every style: the elevation strip goes and the layout closes up as for a trip without altitude;
    /// "duration", "places" and "summit" drop the matching chip (Night Highway) or stat (Road Atlas); "road" drops the
    /// sign. The altitude chip's rule looks at the chips before hiding, so hiding never adds one.
    public static func make(summary: TripShareSummary, style: ShareCardStyleID, unit: DistanceUnit, places: PlaceIndex?,
                            startLabel: String? = nil, endLabel: String? = nil,
                            hideElevation: Bool = false, hidden: Set<String> = []) -> ShareCardDisplay {
        let elevation = hideElevation || hidden.contains(ShareCardDetail.elevation.rawValue) ? nil : summary.route
            .flatMap { ElevationProfile.make(segments: $0, summit: summary.summit, unit: unit, tripDistanceMeters: summary.distanceMeters) }
            .flatMap(ShareCardElevationShape.make)
        let layout = ShareCardGeometry.map(style, hasElevation: elevation != nil)
        var scene: MapScene?
        if style.isMapCard, let places, summary.route?.contains(where: { !$0.points.isEmpty }) == true || summary.start != nil {
            // The cards place their own area names, so the builder places none.
            scene = try? MapSceneBuilder.build(input: MapSceneInput(summary: summary), places: places,
                                               size: (ShareCardGeometry.width, layout.height),
                                               insets: layout.insets, labels: layout.labels)
        }
        let altitudeUnit: ProfileUnit = unit == .miles ? .foot : .meter
        let altitude = summary.summitAltitudeMeters.map { (altitudeUnit == .foot ? $0 / 0.3048 : $0).rounded() }
        let count = placeCount(summary.places)

        // The altitude chip would repeat the highest-point label on the map, so it only stands in when
        // there is no second chip or no marker.
        var chips: [Chip] = [.duration]
        if let count, count.count >= 2 { chips.append(.places) }
        if altitude != nil, chips.count < 2 || summary.summit == nil { chips.append(.altitude) }
        var stats: [Stat] = [.distance, .hours]
        if count != nil { stats.append(.places) }
        if altitude != nil { stats.append(.summit) }
        chips.removeAll { hidden.contains(ShareCardDetail.of($0).rawValue) }
        stats.removeAll { ShareCardDetail.of($0).map { hidden.contains($0.rawValue) } ?? false }
        let road = hidden.contains(roadDetail) ? nil : summary.mainRoad

        return ShareCardDisplay(
            style: style, unit: unit, distance: unit.displayValue(meters: summary.distanceMeters),
            movingSeconds: summary.movingTimeSeconds, title: title(summary.places), day: summary.day,
            placeCount: count?.count, placeNoun: count?.noun, chips: chips, stats: stats,
            crossedCodes: Set((summary.places.regions + summary.places.countries).map(\.code)).sorted(),
            startLabel: startLabel, endLabel: endLabel, summitAltitude: altitude, altitudeUnit: altitudeUnit,
            mainRoad: road, mainRoadName: road.map(TripDisplay.roadName),
            summitName: summary.summit.flatMap(NamedSummit.name(at:)),
            shift: ShareCardGeometry.shift(style, hasElevation: elevation != nil),
            mapTop: layout.top, mapHeight: layout.height, scene: scene, elevation: elevation,
            printTitle: printTitle(summary.places, startLabel: startLabel, endLabel: endLabel),
            routeHasAltitude: summary.route?.contains(where: { $0.points.contains { $0.altitude != nil } }) == true,
            video: style.isMapCard && scene != nil ? CardVideoPlan.make(scene: scene) : nil)
    }
}

/// The parts the share sheet's Details switches off whole on Night Highway, Road Atlas and Print (board, 2026-12-08),
/// named by `PrintBlock`: the title (with date and road sign), the route map, the elevation graph, and the distance
/// with its stats. One choice applies to all three styles. Night Highway has no title.
public enum ShareCardParts {
    /// The style's parts, top to bottom.
    public static func parts(_ style: ShareCardStyleID) -> [PrintBlock] {
        switch style {
        case .nightHighway: [.route, .elevation, .stats]
        case .roadAtlas, .print: [.header, .route, .elevation, .stats]
        case .terrain: []
        }
    }

    /// Whether `part` may be switched off now: the elevation graph always; the others unless `part` is the last of
    /// the style's title, map and stats still shown.
    public static func canHide(_ part: PrintBlock, style: ShareCardStyleID, hidden: Set<PrintBlock>) -> Bool {
        guard part != .elevation else { return true }
        return parts(style).contains { $0 != .elevation && $0 != part && !hidden.contains($0) }
    }
}
