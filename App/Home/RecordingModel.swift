import Foundation
import Observation
import OSLog
import RoadPrintCore

struct TripRowData: Identifiable, Equatable {
    let id: UUID
    let date: Date
    let distanceMeters: Double
    let movingTimeSeconds: TimeInterval
    /// Regions (or countries) crossed, e.g. "Utah · Nevada · California". Nil until processed.
    let placesLine: String?
    /// Shown as its road sign.
    var mainRoad: MainRoad? = nil
}

/// UI state for Home. All recording logic lives in the core `TripRecorder`.
@MainActor
@Observable
final class RecordingModel {
    private(set) var isRecording = false
    private(set) var isBusy = false
    private(set) var startFeedback = 0
    private(set) var endFeedback = 0
    private(set) var startedAt: Date?
    private(set) var gpsUnavailableSince: Date?
    let locationAccess = LocationAccess()
    enum PermissionAlert: String, Identifiable {
        case locationOff, preciseOff
        var id: String { rawValue }
    }
    var permissionAlert: PermissionAlert?

    func waitingForGPS(at date: Date) -> Bool {
        guard isRecording, let since = gpsUnavailableSince else { return false }
        return date.timeIntervalSince(since) >= LocationFixPolicy.freshnessInterval
    }
    private(set) var rows: [TripRowData] = []
    private(set) var replayFinished = false
    /// What to offer after a relaunch with an unfinished trip (S5, S6). Nil when nothing is pending.
    var recovery: Recovery?
    /// Set after a trip ends: `MainTabView` opens its trip screen and clears this.
    var openTripID: UUID?
    /// The trip whose "Trip complete" summary is showing after End Trip.
    var summaryTripID: UUID?
    /// Set when End Trip saved the 3rd trip of a free driver who has not seen the paywall yet. The
    /// trip summary shows first; the paywall opens when it closes (docs/pro.md).
    var paywallAfterSummary = false
    /// True when finishing a trip takes longer than 300 ms ("Finishing your trip…").
    private(set) var isFinishing = false
    /// Where End Trip spends its time (shown to the UI tests in replay mode only).
    private(set) var endBreakdown: String?
    enum Recovery: Equatable, Identifiable {
        case forgotToEnd(stop: LongStop, stopStart: Date, duration: TimeInterval)
        case interrupted(gapStart: Date, gapEnd: Date)
        var id: String {
            switch self {
            case .forgotToEnd: "forgotToEnd"
            case .interrupted: "interrupted"
            }
        }
    }
    private var recoveryEndDate: Date?
    var errorMessage: String?
    /// Debug: how long the final flush took on End, in milliseconds.
    private(set) var lastFlushMilliseconds: Double?
    private(set) var worstAppendMilliseconds: Double = 0

    private let now: @Sendable () -> Date
    private let syncService: any SyncService
    private let syncDebounce: Duration
    private var syncWatcher: Task<Void, Never>?
    private let store: any TripStore
    private let recorder: TripRecorder
    private let makeSource: @Sendable () -> any LocationSource
    private let analyzer = TripAnalyzer()
    private let processing: TripProcessingService
    /// Export all trips and Import trips (You tab).
    let dataTransfer: ImportExportService
    private var source: (any LocationSource)?
    private var consumer: Task<Void, Never>?
    private var lastTimestamp: Date?
    private var didBootstrap = false
    private let pro: ProStore

    init(environment: AppEnvironment, now: @escaping @Sendable () -> Date = { Date() },
         syncDebounce: Duration = .milliseconds(750)) {
        self.now = now
        syncService = environment.syncService
        self.syncDebounce = syncDebounce
        store = environment.tripStore
        recorder = TripRecorder(store: environment.tripStore, clock: now)
        processing = TripProcessingService(store: environment.tripStore)
        dataTransfer = ImportExportService(store: environment.tripStore, processing: processing)
        makeSource = environment.makeLocationSource
        pro = environment.pro
    }

    func bootstrap() async {
        guard !didBootstrap else { return }
        didBootstrap = true
        #if DEBUG
        // Hold the real bootstrap path long enough to capture the delayed loading state.
        if UserDefaults.standard.bool(forKey: "RPDebugSlowStorage") {
            try? await Task.sleep(for: .seconds(3))
        }
        #endif
        do {
            #if DEBUG
            if UserDefaults.standard.bool(forKey: "RPResetStore") {
                for trip in try await store.allTrips() { try await store.delete(id: trip.id) }
                // The 3rd-trip paywall shows once per install; a reset store starts that over.
                AppSettings.hasSeenPaywallAfterThirdTrip = false
            }
            #endif
            #if DEBUG
            // UI tests: leave an unfinished trip behind, as if iOS had killed the app (S5, S6).
            if let kind = UserDefaults.standard.string(forKey: "RPSeedUnfinished") {
                try await store.save(Self.seedUnfinished(kind, now: now()))
            }
            if AppEnvironment.isAppStoreScreenshotCapture {
                try await AppStoreScreenshotHistory.seed(in: store, now: now())
            }
            #endif
            if let trip = try await recorder.resumeIfNeeded() {
                lastTimestamp = trip.points.last?.timestamp
                startedAt = trip.createdAt
                beginCapture()
                recoveryEndDate = trip.points.last?.timestamp
                switch analyzer.unfinishedTripAction(points: trip.points, now: now()) {
                case .none: break
                case .forgotToEnd(let start, let duration):
                    if let stop = analyzer.unfinishedStop(points: trip.points, now: now()) {
                        recovery = .forgotToEnd(stop: stop, stopStart: start, duration: duration)
                    }
                case .interrupted(let start, let end):
                    recovery = .interrupted(gapStart: start, gapEnd: end)
                }
            }
            // Retry trips whose processing failed earlier or was interrupted. Raw points are kept until it works.
            await processing.processPending()
            try await reload()
        } catch {
            errorMessage = error.localizedDescription
        }
    }

    #if DEBUG
    private static func seedUnfinished(_ kind: String, now: Date) -> Trip {
        func point(_ lon: Double, _ t: Date) -> TrackPoint {
            TrackPoint(latitude: 40.76, longitude: lon, timestamp: t, horizontalAccuracy: 5)
        }
        let forgot = kind == "forgot"
        let last = forgot ? now.addingTimeInterval(-9 * 3600) : now.addingTimeInterval(-60)
        let points = [point(-111.90, last.addingTimeInterval(-400)),
                      point(-111.89, last.addingTimeInterval(-200)),
                      point(forgot ? -111.889 : -111.80, last)]
        return Trip(createdAt: points[0].timestamp, status: .recording, points: points)
    }
    #endif

    func start() async {
        guard !isRecording, !isBusy else { return }
        isBusy = true
        defer { isBusy = false }
        switch await locationAccess.request() {
        case .blocked, .unknown: permissionAlert = .locationOff; return
        case .approximate: permissionAlert = .preciseOff; return
        case .precise: break
        }
        await startAuthorized()
    }

    func startAnyway() async {
        guard !isRecording, !isBusy else { return }
        // Recheck after returning from Settings, or if permission changed while the alert was open.
        locationAccess.refresh()
        guard locationAccess.state == .precise || locationAccess.state == .approximate else { permissionAlert = .locationOff; return }
        isBusy = true
        defer { isBusy = false }
        await startAuthorized()
    }

    private func startAuthorized() async {
        do {
            let trip = try await recorder.start()
            startedAt = trip.createdAt
            lastTimestamp = nil
            replayFinished = false
            beginCapture()
            startFeedback += 1
        } catch {
            errorMessage = error.localizedDescription
        }
    }

    func end() async {
        guard isRecording, !isBusy else { return }
        isBusy = true
        defer { isBusy = false }
        endFeedback += 1
        let slow = Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(300))
            if !Task.isCancelled { isFinishing = true }
        }
        defer {
            slow.cancel()
            isFinishing = false
        }
        do {
            let began = ContinuousClock.now
            try await finishCapture()
            let captured = ContinuousClock.now
            try await timedFlush()
            let flushed = ContinuousClock.now
            let endedAt = AppEnvironment.isReplay ? (lastTimestamp ?? now()) : now()
            let trip = try await recorder.end(at: endedAt)
            let ended = ContinuousClock.now
            await processing.process(trip)
            let processed = ContinuousClock.now
            try await reload()
            let reloaded = ContinuousClock.now
            func ms(_ a: ContinuousClock.Instant, _ b: ContinuousClock.Instant) -> Int { Int(Self.milliseconds(since: a, to: b)) }
            endBreakdown = "capture \(ms(began, captured)) ms, flush \(ms(captured, flushed)) ms, end \(ms(flushed, ended)) ms, process \(ms(ended, processed)) ms, reload \(ms(processed, reloaded)) ms"
            AppEnvironment.log.info("End breakdown: \(self.endBreakdown ?? "", privacy: .public)")
            if ProPolicy.shouldShowPaywall(trigger: .tripEnded, completedTrips: rows.count,
                                           hasSeenAfterThirdTrip: AppSettings.hasSeenPaywallAfterThirdTrip,
                                           entitlement: pro.entitlement) {
                AppSettings.hasSeenPaywallAfterThirdTrip = true
                paywallAfterSummary = true
            }
            summaryTripID = trip.id
        } catch {
            errorMessage = error.localizedDescription
        }
    }

    /// S5 "End at the stop": cut the trip at the start of the long stop.
    func endAtRecoveryStop() async {
        guard case .forgotToEnd(let stop, _, _)? = recovery else { return }
        recovery = nil
        do {
            try await finishCapture()
            try await timedFlush()
            let trip = try await recorder.endAtStop(stop)
            await processing.process(trip)
            try await reload()
            openTripID = trip.id
        } catch {
            errorMessage = error.localizedDescription
        }
    }

    /// S6 "End trip here": end at the last recorded point. The trip keeps its gap and is stored as partial.
    func endInterruptedTrip() async {
        guard case .interrupted? = recovery else { return }
        recovery = nil
        do {
            try await finishCapture()
            try await timedFlush()
            let trip = try await recorder.end(at: recoveryEndDate ?? lastTimestamp ?? now())
            await processing.process(trip)
            try await reload()
            openTripID = trip.id
        } catch {
            errorMessage = error.localizedDescription
        }
    }

    /// Deletes a finished trip and refreshes the list.
    func deleteTrip(id: UUID) async {
        do {
            try await store.delete(id: id)
            try await reload()
        } catch {
            errorMessage = error.localizedDescription
        }
    }

    /// Deletes every stored trip when idle and refreshes the list.
    func deleteAllTrips() async throws {
        guard !isRecording, !isBusy else { return }
        isBusy = true
        defer { isBusy = false }
        do {
            for trip in try await store.allTrips() {
                try await store.delete(id: trip.id)
            }
            try await reload()
        } catch {
            // Some deletes may already be saved. Reflect those before offering a retry.
            try? await reload()
            throw error
        }
    }

    private func beginCapture() {
        let source = makeSource()
        self.source = source
        let fixPolicy = LocationFixPolicy(sessionStartedAt: now())
        gpsUnavailableSince = fixPolicy.sessionStartedAt
        let live = source as? CoreLocationSource
        if let live {
            live.setSignalHandler { [weak self, weak live] available in
                Task { @MainActor in
                    guard let self, let live, self.source as? CoreLocationSource === live, self.isRecording else { return }
                    if available { self.gpsUnavailableSince = nil }
                    else if self.gpsUnavailableSince == nil { self.gpsUnavailableSince = self.now() }
                }
            }
        }
        isRecording = true
        let stream = source.points()
        consumer = Task { [recorder] in
            for await point in stream {
                lastTimestamp = point.timestamp
                // Live capture already reports readiness once for the whole Core Location batch.
                if live == nil, gpsUnavailableSince != nil,
                   fixPolicy.accepts(timestamp: point.timestamp, horizontalAccuracy: point.horizontalAccuracy),
                   fixPolicy.isRecent(timestamp: point.timestamp, receivedAt: now()) {
                    gpsUnavailableSince = nil
                }
                let began = ContinuousClock.now
                do { try await recorder.record([point]) } catch { errorMessage = error.localizedDescription }
                worstAppendMilliseconds = max(worstAppendMilliseconds, Self.milliseconds(since: began))
            }
            if AppEnvironment.isReplay { replayFinished = true }
        }
    }

    /// Stops the source and waits until every emitted point is written.
    private func finishCapture() async throws {
        source?.stop()
        await consumer?.value
        consumer = nil
        source = nil
        isRecording = false
    }

    private func timedFlush() async throws {
        let began = ContinuousClock.now
        try await store.flush()
        let ms = Self.milliseconds(since: began)
        lastFlushMilliseconds = ms
        AppEnvironment.log.info("End flush \(ms, privacy: .public) ms; worst append \(self.worstAppendMilliseconds, privacy: .public) ms")
    }

    private static func milliseconds(since start: ContinuousClock.Instant, to end: ContinuousClock.Instant = .now) -> Double {
        let d = start.duration(to: end).components
        return Double(d.seconds) * 1000 + Double(d.attoseconds) / 1e15
    }

    /// Reloads the lists when iCloud reports a change. A burst of signals causes one reload.
    /// Runs until the task is cancelled; call from a `.task`.
    func watchSyncChanges() async {
        var pending: Task<Void, Never>?
        for await _ in syncService.changes() {
            pending?.cancel()
            pending = Task { [weak self, syncDebounce] in
                try? await Task.sleep(for: syncDebounce)
                guard !Task.isCancelled else { return }
                await self?.refreshTrips()
            }
        }
        await pending?.value
    }

    /// Refreshes the lists after an import.
    func refreshTrips() async {
        // The list is hidden during capture. All three end paths reload it before showing it again.
        guard !isRecording else { return }
        do { try await reload() } catch { errorMessage = error.localizedDescription }
    }

    private func reload() async throws {
        rows = try await store.allTrips()
            .filter { $0.status != .recording }
            .sorted { ($0.startedAt ?? $0.createdAt) > ($1.startedAt ?? $1.createdAt) }
            .map { trip in
                // Processed trips carry their stored summary; unprocessed ones fall back to the raw points.
                let stats = trip.summary ?? analyzer.stats(for: trip)
                return TripRowData(
                    id: trip.id,
                    date: trip.startedAt ?? trip.createdAt,
                    distanceMeters: stats.distanceMeters,
                    movingTimeSeconds: stats.movingTimeSeconds,
                    placesLine: TripFormatting.placesLine(trip.places),
                    mainRoad: trip.mainRoad
                )
            }
    }
}
