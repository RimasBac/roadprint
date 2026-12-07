import SwiftUI
import RoadPrintCore

/// The clock the Year Card season uses. DEBUG builds read the launch argument `-RPNow yyyy-MM-dd` (noon,
/// local time), so UI tests can open the season on any date.
enum YearCardClock {
    static func now() -> Date {
        #if DEBUG
        if let text = UserDefaults.standard.string(forKey: "RPNow") {
            let formatter = DateFormatter()
            formatter.locale = Locale(identifier: "en_US_POSIX")
            formatter.dateFormat = "yyyy-MM-dd HH:mm"
            if let date = formatter.date(from: text + " 12:00") { return date }
        }
        #endif
        return Date()
    }

    /// The year the Drive banner and the My map row offer, if any (`YearCardDisplay.offeredYear`).
    static func offeredYear(tripDates: [Date]) -> Int? {
        #if DEBUG
        // App Store screenshots never show the banner; the Year Card UI test asks for it with -RPYearCardEvidence.
        if AppEnvironment.isAppStoreScreenshotCapture, !UserDefaults.standard.bool(forKey: "RPYearCardEvidence") { return nil }
        #endif
        return YearCardDisplay.offeredYear(tripDates: tripDates, now: now(), calendar: .current)
    }
}

/// The App Store link the share text carries; nil until the board adds the app's ID (docs/designs/year-card.md).
enum YearCardLinks {
    static let appStoreID: String? = nil
    static var shareText: String {
        let link = appStoreID.map { " https://apps.apple.com/app/id\($0)?ct=yearcard" } ?? ""
        return String(localized: "Made with RoadPrint", comment: "Year card: text sent with the picture, before the app's link.") + link
    }
}

/// Every word on the Year Card, from the core's `YearCardDisplay`.
struct YearCardTexts: Equatable, Sendable {
    var title: String
    var year: String
    var distanceValue: String
    var distanceUnit: String
    var heroLabel: String
    var tripsLine: String
    var topRoadLine: String?
    var highestLine: String?

    static func make(_ card: YearCardDisplay, locale: Locale = .current) -> YearCardTexts {
        let meters = card.unit == .miles ? card.distance * DistanceUnit.metersPerMile : card.distance * 1000
        let distance = MyMapLogic.totalDistance(meters: meters, unit: card.unit, locale: locale)
        let since = card.since.map { $0.formatted(.dateTime.month(.abbreviated).year().locale(locale)) } ?? ""
        var parts = [MyMapLogic.tripCount(card.tripCount)]
        if let count = card.placeCount, let noun = card.placeNoun {
            parts.append("\(count.formatted()) \(ShareCardText.placeNoun(noun))")
        }
        let top = card.topRoad.map {
            String(localized: "Most driven: \($0.name) · \(MyMapLogic.tripCount($0.trips))",
                   comment: "My map share card, beside the road sign: the road most trips were on and how many trips.")
        }
        let highest = card.highestPoint.map { point -> String in
            let altitude = TripMapView.altitudeText(point.altitudeMeters, unit: card.unit)
            if let name = point.name {
                return String(localized: "Highest point · \(altitude) · \(name)",
                              comment: "Year card: the year's highest point, its height and the pass's name, e.g. Highest point · 7,238 ft · Donner Summit.")
            }
            return String(localized: "Highest point · \(altitude)", comment: "Year card: the year's highest point and its height.")
        }
        return YearCardTexts(
            title: String(localized: "My road", comment: "Year card title, before the year: MY ROAD · 2026."),
            year: String(card.year), distanceValue: distance.value, distanceUnit: distance.unit,
            heroLabel: String(localized: "Tracked in RoadPrint · since \(since)",
                              comment: "Year card, under the big number: the distance counts only trips recorded since this month and year, e.g. since Nov 2026."),
            tripsLine: parts.joined(separator: " · "), topRoadLine: top, highestLine: highest)
    }
}

/// The Year Card (1080 × 1920): the year's road network on the night map, the year's tracked distance,
/// trips and places, the most driven road, the highest point and the signature. Laid out like
/// `MyMapCard`, with the title above a lower network. Lay it out at `ShareCardMetrics.size` and scale it.
struct YearCard: View {
    let card: YearCardDisplay
    let texts: YearCardTexts
    /// Off: the land and the labels stay, the route lines go.
    let showMap: Bool

    private typealias M = ShareCardMetrics
    private typealias Night = Color.RP.Night

    static let titleBaseline: CGFloat = 128
    static let numberBaseline: CGFloat = 400
    static let labelBaseline: CGFloat = 423
    static let tripsBaseline: CGFloat = 440
    static let roadTop: CGFloat = 462.67
    static let highestTop: CGFloat = 488
    static let rowHeight: CGFloat = 21.33

    var body: some View {
        ZStack(alignment: .topLeading) {
            Night.background
            if let scene = card.heat {
                let base = HeatMapArt.base(scene, scheme: .dark, displayScale: M.exportScale, labels: false)
                let labels = card.labels
                let lines = showMap
                Canvas { context, _ in
                    base.draw(&context)
                    if lines {
                        HeatMapArt.draw(scene.lines, palette: HeatMapArt.nightPalette, glow: true, softHalo: 4, in: &context)
                    }
                    for label in labels {
                        let text = Text(label.text.uppercased()).font(.rpText(size: 12.67, weight: .semibold)).tracking(3)
                            .foregroundColor(Night.textSecondary.opacity(label.opacity))
                        let b = label.bounds
                        context.draw(context.resolve(text), at: CGPoint(x: b.x + b.width / 2, y: b.y + b.height / 2), anchor: .center)
                    }
                }
                .frame(width: M.size.width, height: CGFloat(card.mapHeight))
                .overlay(alignment: .top) {
                    LinearGradient(colors: [Night.background, Night.background.opacity(0)], startPoint: .top, endPoint: .bottom)
                        .frame(height: M.fadeTop)
                }
                .overlay(alignment: .bottom) {
                    LinearGradient(colors: [Night.background.opacity(0), Night.background], startPoint: .top, endPoint: .bottom)
                        .frame(height: M.fadeBottom)
                }
                .clipped()
            }
            CardPlace.baseline(Self.titleBaseline) {
                (Text(verbatim: texts.title.uppercased() + " · ") + Text(verbatim: texts.year).foregroundColor(Night.accentText))
                    .font(.custom(RPFont.number, fixedSize: 30))
                    .foregroundStyle(Night.text)
                    .lineLimit(1)
                    .minimumScaleFactor(0.6)
            }
            CardPlace.baseline(Self.numberBaseline, x: M.margin - 2) {
                HStack(alignment: .firstTextBaseline, spacing: 6) {
                    Text(texts.distanceValue)
                        .font(.custom(RPFont.number, fixedSize: 84))
                        .tracking(-0.5)
                        .foregroundStyle(Night.text)
                    Text(texts.distanceUnit)
                        .font(.custom(RPFont.number, fixedSize: 24))
                        .tracking(1)
                        .textCase(.uppercase)
                        .foregroundStyle(Night.accentText)
                }
                .lineLimit(1)
                .minimumScaleFactor(0.5)
            }
            CardPlace.baseline(Self.labelBaseline) {
                Text(texts.heroLabel.uppercased())
                    .font(.rpText(size: 11, weight: .semibold))
                    .tracking(1.5)
                    .foregroundStyle(Night.textSecondary)
                    .lineLimit(1)
                    .minimumScaleFactor(0.6)
            }
            CardPlace.baseline(Self.tripsBaseline) {
                Text(texts.tripsLine)
                    .font(.rpText(size: 14, weight: .semibold))
                    .foregroundStyle(Night.text)
                    .lineLimit(1)
                    .minimumScaleFactor(0.6)
            }
            if let road = card.topRoad, let line = texts.topRoadLine {
                CardPlace.top(Self.roadTop) {
                    HStack(spacing: 8) {
                        RoadSign(road: road.road, height: Self.rowHeight, detailHeight: 64)
                        Text(verbatim: line)
                            .font(.rpText(size: 10, weight: .medium))
                            .foregroundStyle(Night.textSecondary)
                            .lineLimit(1)
                            .minimumScaleFactor(0.7)
                    }
                    .frame(height: Self.rowHeight)
                }
            }
            if let line = texts.highestLine {
                CardPlace.top(card.topRoad == nil ? Self.roadTop : Self.highestTop) {
                    Text(verbatim: line)
                        .font(.rpText(size: 10, weight: .medium))
                        .foregroundStyle(Night.textSecondary)
                        .lineLimit(1)
                        .minimumScaleFactor(0.7)
                        .frame(height: 12, alignment: .leading)
                }
            }
            CardPlace.signature(word: Night.accentText, caption: Night.textSecondary)
        }
        .frame(width: M.size.width, height: M.size.height, alignment: .topLeading)
        .clipped()
        .environment(\.colorScheme, .dark)
        .dynamicTypeSize(.large)
    }
}

/// Make and share the Year Card: the "Show map" switch, a preview and the system share sheet.
struct YearCardSheet: View {
    let year: Int

    @Environment(\.appEnvironment) private var environment
    @Environment(\.dismiss) private var dismiss
    @Environment(\.displayScale) private var displayScale
    @State private var card: YearCardDisplay?
    @State private var showMap = true
    @State private var exported: Image?

    var body: some View {
        NavigationStack {
            VStack(alignment: .leading, spacing: RPSpace.l) {
                if let card, card.tripCount < YearCardDisplay.minimumTrips {
                    Text("Your \(String(year)) year card needs at least 3 trips from \(String(year)).",
                         comment: "Year card sheet when the year has fewer than 3 trips; both placeholders are the year.")
                        .font(RPType.body)
                        .foregroundStyle(Color.RP.textSecondary)
                        .accessibilityIdentifier("yearCardEmpty")
                    Spacer()
                } else if let card {
                    VStack(alignment: .leading, spacing: RPSpace.xs) {
                        Toggle(isOn: $showMap) {
                            Text("Show map", comment: "Year card sheet: switch that draws the year's roads on the card.")
                        }
                        .tint(Color.RP.accentText)
                        .accessibilityIdentifier("yearCardShowMap")
                        Text("Your map shows the roads you drive. Check your company's social media rules.",
                             comment: "Year card sheet, under the Show map switch.")
                            .font(RPType.statLabel)
                            .foregroundStyle(Color.RP.textSecondary)
                    }
                    GeometryReader { proxy in
                        let size = ShareCardMetrics.size
                        let scale = min(proxy.size.width / size.width, proxy.size.height / size.height)
                        YearCard(card: card, texts: YearCardTexts.make(card), showMap: showMap)
                            .scaleEffect(scale)
                            .frame(width: size.width * scale, height: size.height * scale)
                            .clipShape(RoundedRectangle(cornerRadius: RPRadius.card))
                            .overlay {
                                RoundedRectangle(cornerRadius: RPRadius.card)
                                    .strokeBorder(Color.RP.border, lineWidth: RPSize.hairline(displayScale: displayScale))
                            }
                            .frame(maxWidth: .infinity, maxHeight: .infinity)
                            .accessibilityIdentifier("yearCardPreview")
                    }
                    if let exported {
                        ShareLink(item: exported, message: Text(verbatim: YearCardLinks.shareText),
                                  preview: SharePreview(Text(verbatim: "RoadPrint \(year)"), image: exported)) {
                            Text("Share")
                        }
                        .buttonStyle(.rpPrimary)
                        .accessibilityIdentifier("shareYearCardButton")
                    } else {
                        ProgressView().frame(maxWidth: .infinity).frame(height: RPSize.buttonHeight)
                    }
                } else {
                    ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
                }
            }
            .padding(RPSpace.screenMargin)
            .background(Color.RP.background.ignoresSafeArea())
            .navigationTitle(Text("Your \(String(year)) year card", comment: "Year card: sheet title and the My map row; the placeholder is the year."))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("Done") { dismiss() }
                }
            }
        }
        .task { await load() }
        .task(id: RenderKey(ready: card != nil, showMap: showMap)) { render() }
    }

    private struct RenderKey: Equatable { let ready: Bool; let showMap: Bool }

    private func load() async {
        let stored = (try? await environment.tripStore.allTrips()) ?? []
        let unit = environment.profile.distanceUnit
        let year = year
        let made = await Task.detached(priority: .userInitiated) { () -> YearCardDisplay in
            YearCardDisplay.make(trips: stored.compactMap(HeatTripInfo.init), year: year, now: YearCardClock.now(),
                                 calendar: .current, unit: unit, places: try? PlaceIndex.bundled())
        }.value
        guard !Task.isCancelled else { return }
        card = made
        showMap = made.defaultShowMap
    }

    @MainActor private func render() {
        guard let card else { return }
        exported = nil
        let renderer = ImageRenderer(content: YearCard(card: card, texts: YearCardTexts.make(card), showMap: showMap))
        renderer.scale = ShareCardMetrics.exportScale
        if let image = renderer.uiImage { exported = Image(uiImage: image) }
    }
}

/// The Drive tab's invitation to make the Year Card (Dec 1 – Jan 31, three or more trips). Closing it hides it
/// for that year; the My map row still offers the card.
struct YearCardBanner: View {
    let year: Int
    let open: () -> Void
    let close: () -> Void

    var body: some View {
        HStack(alignment: .top, spacing: RPSpace.m) {
            Button(action: open) {
                VStack(alignment: .leading, spacing: RPSpace.xs) {
                    Text("Your \(String(year)) on the road", comment: "Drive tab banner title; the placeholder is the year.")
                        .font(RPType.subtitle)
                        .foregroundStyle(Color.RP.text)
                    Text("Make your year card", comment: "Drive tab banner, under its title.")
                        .font(RPType.statLabel)
                        .foregroundStyle(Color.RP.accentText)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("yearCardBanner")
            Button(action: close) {
                Image(systemName: "xmark")
                    .font(RPType.statLabel.weight(.semibold))
                    .foregroundStyle(Color.RP.textSecondary)
                    .frame(width: RPSize.minTouch, height: RPSize.minTouch)
            }
            .accessibilityLabel(Text("Not now"))
            .accessibilityIdentifier("yearCardBannerClose")
        }
        .padding(.leading, RPSpace.l)
        .padding(.vertical, RPSpace.s)
        .rpCard()
    }
}
