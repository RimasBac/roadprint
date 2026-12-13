import Dispatch
import Foundation
import RoadPrintCore

/// The Android app's view of the shared core (docs/designs/android-app-0.1.md).
/// Recording, fix filtering, processing, storage, map scenes and display values all happen in the core;
/// this class only wires them together and speaks JSON. Plain Swift (no JNI), so it is tested on Linux.
/// Calls block until the core's actors finish: call them from plain threads (Kotlin's IO threads),
/// never from Swift concurrency.
public final class AndroidCore: @unchecked Sendable {
    public enum AndroidCoreError: Error, CustomStringConvertible, Equatable {
        case notOpen
        case badInput(String)
        case noTrip(String)
        public var description: String {
            switch self {
            case .notOpen: "core not opened"
            case .badInput(let what): "bad input: \(what)"
            case .noTrip(let id): "no trip \(id)"
            }
        }
    }

    private struct State: Sendable {
        let store: FileTripStore
        let recorder: TripRecorder
        let processor: TripProcessor
        let places: PlaceIndex
        let areas: AreaNamer
        /// Start of the current capture session: fixes from before it are cached locations and are
        /// dropped (LocationFixPolicy). Reset to "now" on start and on resume, as iOS does.
        var sessionStartedAt: Date?
    }

    private let lock = NSLock()
    private var state: State?
    /// The import waiting for the driver's confirmation (iOS import preview sheet).
    private var pendingImport: ImportPlan?
    private let clock: @Sendable () -> Date
    /// IDs for imported GPX tracks. Tests fix them: the privacy trim, and so every route shape, depends on the ID.
    private let makeID: @Sendable () -> UUID

    public init(clock: @escaping @Sendable () -> Date = { Date() }, makeID: @escaping @Sendable () -> UUID = { UUID() }) {
        self.clock = clock
        self.makeID = makeID
    }

    // MARK: - lifecycle

    /// Loads the bundled data and opens `<directory>/trips`, resumes a trip still recording, and processes
    /// ended trips that still have raw points. If the open trip needs the driver's decision (iOS recovery
    /// sheet), says which: → `{"recording": Bool, "recovery": {"kind": "forgotToEnd", "stopSeconds": n}
    /// | {"kind": "interrupted"}?}`. Answer with `endAtStop()`, `endAtLastPoint()`, or keep recording.
    public func open(directory: String, places: Data, roads: Data, areas: Data) throws -> Data {
        let placeIndex = try PlaceIndex(data: places)
        let processor = TripProcessor(placeIndex: placeIndex, roadIndex: try RoadIndex(data: roads))
        let areaNamer = try AreaNamer(data: areas)
        let store = try FileTripStore(directory: URL(fileURLWithPath: directory).appendingPathComponent("trips", isDirectory: true))
        let recorder = TripRecorder(store: store, clock: clock)
        let now = clock()

        var recovery: [String: Any]?
        let active = try blocking { try await recorder.resumeIfNeeded() }
        if let active {
            switch TripAnalyzer().unfinishedTripAction(points: active.points, now: now) {
            case .forgotToEnd(_, let duration): recovery = ["kind": "forgotToEnd", "stopSeconds": duration]
            case .interrupted: recovery = ["kind": "interrupted"]
            case .none: break
            }
        }
        for trip in try blocking({ try await store.allTrips() }) where trip.needsProcessing {
            let processed = processor.process(trip)
            try blocking { try await store.save(processed) }
        }
        let recording = active != nil
        lock.withLock {
            state = State(store: store, recorder: recorder, processor: processor, places: placeIndex, areas: areaNamer,
                          sessionStartedAt: recording ? now : nil)
        }
        var out: [String: Any] = ["recording": recording]
        if let recovery { out["recovery"] = recovery }
        return try JSONSerialization.data(withJSONObject: out)
    }

    /// Recovery "End at the stop": cuts the open trip at its long stop, processes it. → `{"id"}`.
    public func endAtStop() throws -> Data {
        let s = try current()
        guard let active = try blocking({ try await s.store.activeTrip() }),
              let stop = TripAnalyzer().unfinishedStop(points: active.points, now: clock()) else {
            throw AndroidCoreError.badInput("no long stop to end at")
        }
        let ended = try blocking { try await s.recorder.endAtStop(stop) }
        return try finish(ended, in: s)
    }

    /// Recovery "End trip here": ends the open trip at its last point (partial if a gap remains). → `{"id"}`.
    public func endAtLastPoint() throws -> Data {
        let s = try current()
        guard let active = try blocking({ try await s.store.activeTrip() }) else { throw AndroidCoreError.badInput("nothing recording") }
        let at = active.points.last?.timestamp ?? clock()
        let ended = try blocking { try await s.recorder.end(at: at) }
        return try finish(ended, in: s)
    }

    private func finish(_ ended: Trip, in s: State) throws -> Data {
        lock.withLock { state?.sessionStartedAt = nil }
        if ended.needsProcessing {
            let processed = s.processor.process(ended)
            try blocking { try await s.store.save(processed) }
        }
        return try object(["id": ended.id.uuidString.lowercased()])
    }

    /// Career and totals for Drive and You: `{"careerDistance", "trips", "movingSeconds"}`, the distance
    /// unrounded in `unit`.
    public func overview(unit: String) throws -> Data {
        let s = try current()
        let u = try Self.unit(unit)
        let trips = try blocking { try await s.store.allTrips() }.filter { $0.status != .recording }
        let stats = trips.map { TripDisplay.stats($0) }
        return try object(["careerDistance": u.convert(meters: stats.reduce(0) { $0 + $1.distanceMeters }),
                           "trips": trips.count,
                           "movingSeconds": stats.reduce(0) { $0 + $1.movingTimeSeconds }])
    }

    // MARK: - recording

    /// → `{"id","startedAtMs"}`.
    public func start() throws -> Data {
        let s = try current()
        let trip = try blocking { try await s.recorder.start() }
        lock.withLock { state?.sessionStartedAt = trip.createdAt }
        return try object(["id": trip.id.uuidString.lowercased(), "startedAtMs": ms(trip.createdAt)])
    }

    /// The trip being recorded `{"id","startedAtMs","points"}`, or `{}`.
    public func recording() throws -> Data {
        let s = try current()
        guard let trip = try blocking({ try await s.store.activeTrip() }) else { return try object([:]) }
        return try object(["id": trip.id.uuidString.lowercased(), "startedAtMs": ms(trip.createdAt), "points": trip.points.count])
    }

    /// `[{"lat","lon","alt"?,"t" (ms),"hAcc","vAcc"?}]` → the number of fixes kept. The store buffers them.
    public func addFixes(_ data: Data) throws -> Int {
        let s = try current()
        guard let items = try JSONSerialization.jsonObject(with: data) as? [[String: Any]] else {
            throw AndroidCoreError.badInput("fixes must be a JSON array of objects")
        }
        let points: [TrackPoint] = try items.map { item in
            func number(_ key: String) -> Double? { (item[key] as? NSNumber)?.doubleValue }
            guard let lat = number("lat"), let lon = number("lon"), let t = number("t"), let hAcc = number("hAcc") else {
                throw AndroidCoreError.badInput("fix needs lat, lon, t, hAcc")
            }
            return TrackPoint(latitude: lat, longitude: lon, altitude: number("alt"),
                              timestamp: Date(timeIntervalSince1970: t / 1000), horizontalAccuracy: hAcc,
                              verticalAccuracy: number("vAcc"))
        }
        let policy = LocationFixPolicy(sessionStartedAt: s.sessionStartedAt ?? .distantFuture)
        let kept = points.filter { policy.accepts(timestamp: $0.timestamp, horizontalAccuracy: $0.horizontalAccuracy) }
        guard !kept.isEmpty else { return 0 }
        try blocking { try await s.recorder.record(kept) }
        return kept.count
    }

    /// Writes buffered points. Call when the app or the recording service goes to the background.
    public func flush() throws {
        let s = try current()
        try blocking { try await s.store.flush() }
    }

    /// Ends the recording at `atMs` and processes it. If processing can't run, the raw points are kept
    /// and `open` retries. → `{"id"}`.
    public func end(atMs: Int64) throws -> Data {
        let s = try current()
        let ended = try blocking { try await s.recorder.end(at: Date(timeIntervalSince1970: Double(atMs) / 1000)) }
        return try finish(ended, in: s)
    }

    // MARK: - trips

    /// Ended trips, newest first, as `[TripRowDisplay]` (dates in ms since 1970).
    public func list(unit: String) throws -> Data {
        let s = try current()
        let unit = try Self.unit(unit)
        let rows = try blocking({ try await s.store.allTrips() })
            .filter { $0.status != .recording }
            .map { TripDisplay.row($0, unit: unit) }
        return try Self.encoder.encode(rows)
    }

    /// `TripDetailDisplay`, with the map scene sized `width`×`height` (dp). Start and end areas are
    /// labelled with `areaFormat`, the app's localized string with `%s` for the place ("%s area").
    public func detail(id: String, unit: String, width: Double, height: Double, areaFormat: String = "%s") throws -> Data {
        let s = try current()
        let trip = try find(id, in: s)
        let others = try blocking { try await s.store.allTrips() }
            .filter { $0.id != trip.id && $0.status != .recording }
            .reduce(0.0) { $0 + TripDisplay.stats($1).distanceMeters }
        let display = TripDisplay.detail(trip, unit: try Self.unit(unit), places: s.places, areas: s.areas,
                                         areaLabel: { areaFormat.replacingOccurrences(of: "%s", with: $0) },
                                         otherTripsMeters: others, size: (width, height))
        return try Self.encoder.encode(display)
    }

    /// `ShareCardDisplay` for a map card (nightHighway, roadAtlas), made only from the trip's share summary.
    /// `timeZone` is the phone's zone (Foundation on Android may not know it); `areaFormat` as in `detail`.
    /// `hideElevation` and `hidden` (a JSON array of chip/stat raw values and "road") are the map cards' Details.
    public func shareCard(id: String, unit: String, style: String, areaFormat: String = "%s", timeZone: String,
                          hideElevation: Bool = false, hidden: Data = Data("[]".utf8)) throws -> Data {
        let s = try current()
        let trip = try find(id, in: s)
        guard let styleID = ShareCardStyleID(rawValue: style) else { throw AndroidCoreError.badInput("style") }
        let zone = TimeZone(identifier: timeZone) ?? TimeZone(identifier: "UTC")!
        guard let summary = TripShareSummary.make(from: trip, options: ShareOptions(includeRoute: true, timeZone: zone)) else {
            throw AndroidCoreError.badInput("trip not processed")
        }
        func label(_ area: ApproximateArea?) -> String? {
            area.flatMap { s.areas.name(for: $0) }.map { areaFormat.replacingOccurrences(of: "%s", with: $0) }
        }
        let route = trip.route
        // A trip shorter than the trim stores one circle as both ends: label it once (as iOS).
        let end = route?.start == route?.end ? nil : label(route?.end)
        let hiddenKeys = Set((try? JSONDecoder().decode([String].self, from: hidden)) ?? [])
        let card = ShareCardDisplay.make(summary: summary, style: styleID, unit: try Self.unit(unit), places: s.places,
                                         startLabel: label(route?.start), endLabel: end, hideElevation: hideElevation, hidden: hiddenKeys)
        return try Self.encoder.encode(card)
    }

    /// `MyMapDisplay` for the Map tab: `filter` is a `HeatMapFilter` as JSON (`{}` for the default), `pro` the
    /// entitlement, `width` the map's width in dp (the heat scene is laid out for it), `timeZone` the phone's zone.
    public func myMap(unit: String, filter: Data, pro: Bool, width: Double, timeZone: String) throws -> Data {
        let s = try current()
        let requested = (try? JSONDecoder().decode(HeatMapFilter.self, from: filter)) ?? HeatMapFilter(period: pro ? .allTime : .last30Days)
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: timeZone) ?? TimeZone(identifier: "UTC")!
        let trips = try blocking { try await s.store.allTrips() }.compactMap(HeatTripInfo.init)
        let display = MyMapDisplay.make(trips: trips, filter: requested, entitlement: pro ? .pro : .free, now: clock(),
                                        calendar: calendar, unit: try Self.unit(unit), places: s.places, width: width)
        return try Self.encoder.encode(display)
    }

    /// `MyMapCardDisplay` for Share my map, with the same filter and entitlement as `myMap`.
    public func myMapCard(unit: String, filter: Data, pro: Bool, timeZone: String) throws -> Data {
        let s = try current()
        let requested = (try? JSONDecoder().decode(HeatMapFilter.self, from: filter)) ?? HeatMapFilter(period: pro ? .allTime : .last30Days)
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: timeZone) ?? TimeZone(identifier: "UTC")!
        let trips = try blocking { try await s.store.allTrips() }.compactMap(HeatTripInfo.init)
        let card = MyMapCardDisplay.make(trips: trips, filter: requested, entitlement: pro ? .pro : .free, now: clock(),
                                         calendar: calendar, unit: try Self.unit(unit), places: s.places)
        return try Self.encoder.encode(card)
    }

    /// `YearCardDisplay` for the Year Card (docs/designs/year-card.md): `year` 0 for this season (Dec–Jan),
    /// `scene` false to skip the heat scene when only `offered` is needed (the Drive banner).
    public func yearCard(unit: String, year: Int, scene: Bool, timeZone: String) throws -> Data {
        let s = try current()
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: timeZone) ?? TimeZone(identifier: "UTC")!
        let now = clock()
        let inSeason = YearCardDisplay.targetYear(now: now, calendar: calendar) != nil
        let trips = year == 0 && !inSeason ? [] : try blocking { try await s.store.allTrips() }.compactMap(HeatTripInfo.init)
        let card = YearCardDisplay.make(trips: trips, year: year, now: now, calendar: calendar, unit: try Self.unit(unit),
                                        places: s.places, scene: scene)
        return try Self.encoder.encode(card)
    }

    public func delete(id: String) throws {
        let s = try current()
        guard let uuid = UUID(uuidString: id) else { throw AndroidCoreError.badInput("id") }
        try blocking { try await s.store.delete(id: uuid) }
    }

    /// A GPX or RoadPrint JSON file through the core's importer (TripImporter), processed and saved.
    /// → `{"ids":[…], "alreadyHere": n}`.
    public func importFile(_ data: Data, fileName: String) throws -> Data {
        let s = try current()
        let existing = try blocking { try await s.store.allTrips() }
        let profile = UserProfile(displayName: "", distanceUnit: .kilometers, createdAt: clock())
        let plan = try TripImporter.plan(data: data, fileName: fileName, existing: existing, localProfile: profile, now: clock(), makeID: makeID)
        var ids: [String] = []
        for trip in plan.toInsert + plan.toReplace {
            let ready = trip.needsProcessing ? s.processor.process(trip) : trip
            try blocking { try await s.store.save(ready) }
            ids.append(ready.id.uuidString.lowercased())
        }
        return try object(["ids": ids, "alreadyHere": plan.alreadyHere])
    }

    // MARK: - your data (iOS ImportExportService)

    /// The export files, as iOS writes them: `{"json": name, "gpx": name}` plus the bytes from `exportJSON` /
    /// `exportGPX`. Only ended trips. Throws `badInput("no trips")` when there is nothing to export.
    public func exportNames() throws -> Data {
        let now = clock()
        return try object(["json": ExportFileNames.json(on: now), "gpx": ExportFileNames.gpx(on: now)])
    }

    public func exportJSON(appVersion: String) throws -> Data {
        let trips = try exportableTrips()
        return try TripArchive(exportedAt: clock(), appVersion: appVersion, trips: trips).encoded()
    }

    public func exportGPX() throws -> Data {
        GPXWriter.document(trips: try exportableTrips())
    }

    private func exportableTrips() throws -> [Trip] {
        let s = try current()
        let trips = try blocking { try await s.store.allTrips() }.filter { $0.status != .recording }
        guard !trips.isEmpty else { throw AndroidCoreError.badInput("no trips") }
        return trips
    }

    /// Reads a GPX or RoadPrint JSON file and keeps the plan until `applyImport`. → `{"found", "alreadyHere",
    /// "importCount", "noTimes", "tooShort", "recording"}`. Throws `ImportError` (its `message` is the alert text).
    public func importPreview(_ data: Data, fileName: String) throws -> Data {
        let s = try current()
        let existing = try blocking { try await s.store.allTrips() }
        let profile = UserProfile(displayName: "", distanceUnit: .kilometers, createdAt: clock())
        let plan = try TripImporter.plan(data: data, fileName: fileName, existing: existing, localProfile: profile, now: clock(), makeID: makeID)
        lock.withLock { pendingImport = plan }
        func skipped(_ r: ImportSkipReason) -> Int { plan.skipped.filter { $0.reason == r }.count }
        return try object(["found": plan.found, "alreadyHere": plan.alreadyHere, "importCount": plan.toInsert.count + plan.toReplace.count,
                           "noTimes": skipped(.noTimes), "tooShort": skipped(.tooShort), "recording": skipped(.recording)])
    }

    /// Saves the previewed trips (processing GPX tracks), as iOS applies an `ImportPlan`. → the number added.
    public func applyImport() throws -> Int {
        let s = try current()
        guard let plan = lock.withLock({ pendingImport }) else { throw AndroidCoreError.badInput("nothing to import") }
        for trip in plan.toInsert + plan.toReplace {
            let ready = trip.needsProcessing ? s.processor.process(trip) : trip
            try blocking { try await s.store.save(ready) }
        }
        try blocking { try await s.store.flush() }
        lock.withLock { pendingImport = nil }
        return plan.toInsert.count + plan.toReplace.count
    }

    public func cancelImport() { lock.withLock { pendingImport = nil } }

    /// iOS "Delete all data": every trip, one by one. Settings stay.
    public func deleteAll() throws {
        let s = try current()
        for trip in try blocking({ try await s.store.allTrips() }) where trip.status != .recording {
            try blocking { try await s.store.delete(id: trip.id) }
        }
    }

    // MARK: - helpers

    /// "mi" or "km" for an ISO 3166-1 region code (`DistanceUnit.default(forRegionCode:)`).
    public static func defaultUnit(region: String) -> String {
        DistanceUnit.default(forRegionCode: region.isEmpty ? nil : region) == .miles ? "mi" : "km"
    }

    static func unit(_ code: String) throws -> DistanceUnit {
        switch code {
        case "km": .kilometers
        case "mi": .miles
        default: throw AndroidCoreError.badInput("unit must be km or mi")
        }
    }

    /// Display JSON: sorted keys, dates as milliseconds since 1970 (Kotlin reads them as Long).
    static var encoder: JSONEncoder {
        let e = JSONEncoder()
        e.outputFormatting = [.sortedKeys]
        e.dateEncodingStrategy = .millisecondsSince1970
        return e
    }

    /// The stored trip with this ID (for the facade's other files).
    func trip(_ id: String) throws -> Trip { try find(id, in: current()) }

    /// Every stored trip as the heat map reads it (the 3D Year Card, TerrainCardFacade).
    func heatTrips() throws -> [HeatTripInfo] {
        let s = try current()
        return try blocking { try await s.store.allTrips() }.compactMap(HeatTripInfo.init)
    }

    private func current() throws -> State {
        guard let s = lock.withLock({ state }) else { throw AndroidCoreError.notOpen }
        return s
    }

    private func find(_ id: String, in s: State) throws -> Trip {
        guard let uuid = UUID(uuidString: id), let trip = try blocking({ try await s.store.trip(id: uuid) }) else {
            throw AndroidCoreError.noTrip(id)
        }
        return trip
    }

    private func ms(_ date: Date) -> Int64 { Int64((date.timeIntervalSince1970 * 1000).rounded()) }

    private func object(_ dictionary: [String: Any]) throws -> Data { try JSONSerialization.data(withJSONObject: dictionary) }
}

/// Runs an async body to completion from a plain (non-Swift-concurrency) thread.
func blocking<T: Sendable>(_ body: @escaping @Sendable () async throws -> T) throws -> T {
    let box = BlockingBox<T>()
    let done = DispatchSemaphore(value: 0)
    Task {
        do { box.result = .success(try await body()) } catch { box.result = .failure(error) }
        done.signal()
    }
    done.wait()
    return try box.result!.get()
}

/// The result slot for `blocking`: written by the task before it signals, read after the wait.
final class BlockingBox<T: Sendable>: @unchecked Sendable {
    var result: Result<T, Error>?
}
