import Foundation

// The share-card video's motion, for apps that draw it from the core (the Android app today). Same rules as
// iOS App/Share/CardVideo.swift (`CardVideo.Timing`) and App/Share/ShareCard.swift (`CardMotion`,
// `ShareCardArt.fraction`); iOS moves onto these after the App Store launch (AGENTS.md §7.9). The app only
// encodes: it draws each frame with the values below.

/// When things happen in the 5-second video: the empty map waits a moment, the route draws itself (eased
/// out, so it sets off at once and settles into the end), then the finished card holds.
public struct CardVideoTiming: Sendable, Codable, Equatable {
    public var fps: Int
    /// The empty map before the route starts: short, so the first second already moves.
    public var hold: Double
    public var draw: Double
    /// The finished card at the end, long enough to read the number.
    public var end: Double
    /// The highest point and the end fade in over this long once the route reaches them.
    public var fade: Double

    public init(fps: Int = 30, hold: Double = 0.2, draw: Double = 2.8, end: Double = 2.0, fade: Double = 0.25) {
        self.fps = fps
        self.hold = hold
        self.draw = draw
        self.end = end
        self.fade = fade
    }

    public static let standard = CardVideoTiming()

    public var duration: Double { hold + draw + end }
    public var frameCount: Int { Int((duration * Double(fps)).rounded()) }

    /// Ease-out cubic: 1 − (1 − t)³ (Designer, ROA-60).
    public static func eased(_ x: Double) -> Double {
        let t = min(max(x, 0), 1)
        return 1 - pow(1 - t, 3)
    }

    /// How much of the route frame `frame` shows: 0 while holding, eased while drawing, then 1.
    public func progress(atFrame frame: Int) -> Double {
        progress(at: Double(frame) / Double(fps))
    }

    public func progress(at seconds: Double) -> Double {
        if seconds <= hold { return 0 }
        if seconds >= hold + draw { return 1 }
        return Self.eased((seconds - hold) / draw)
    }

    /// When the route's tip reaches `progress` (the inverse of the ease-out): hold + draw·(1 − ∛(1 − p)).
    public func time(atProgress progress: Double) -> Double {
        if progress <= 0 { return hold }
        if progress >= 1 { return hold + draw }
        return hold + draw * (1 - cbrt(1 - progress))
    }

    /// The same number for every frame that looks the same: the empty map at the start, and the finished
    /// card once the last fade is over. Nil while something moves.
    public func stillKey(at seconds: Double) -> Double? {
        if seconds <= hold { return -1 }
        if seconds >= hold + draw + fade { return -2 }
        return nil
    }

    /// 0 → 1 over `fade` once the route's tip passes `mark` (a share of the route); 1 for the picture
    /// (`seconds` nil).
    public func appear(at mark: Double, seconds: Double?) -> Double {
        guard let seconds else { return 1 }
        return min(max((seconds - time(atProgress: mark)) / fade, 0), 1)
    }
}

/// What one video frame shows.
public struct CardVideoFrame: Sendable, Codable, Equatable {
    /// How much of the route is drawn (also the number's count-up and the elevation strip's clip).
    public var progress: Double
    /// The highest point's opacity; its triangle grows from 0.6× to full size with it.
    public var summit: Double
    /// The end ring's and end name's opacity.
    public var end: Double
    /// True when this frame looks exactly like the one before it, so the encoder can reuse that picture.
    public var repeatsPrevious: Bool

    public init(progress: Double, summit: Double, end: Double, repeatsPrevious: Bool) {
        self.progress = progress
        self.summit = summit
        self.end = end
        self.repeatsPrevious = repeatsPrevious
    }

    /// The picture: everything drawn.
    public static let still = CardVideoFrame(progress: 1, summit: 1, end: 1, repeatsPrevious: false)
}

/// Every frame of a map card's video, worked out from the card's scene.
public struct CardVideoPlan: Sendable, Codable, Equatable {
    public var fps: Int
    public var frames: [CardVideoFrame]

    public static func make(scene: MapScene?, timing: CardVideoTiming = .standard) -> CardVideoPlan {
        make(recorded: scene?.routes.filter { $0.kind == .recorded }.map(\.points) ?? [],
             summit: scene?.summit?.position, timing: timing)
    }

    /// The frames for these recorded lines (in drawing order) with the highest point at `summit`, if any.
    public static func make(recorded: [[PlanePoint]], summit: PlanePoint?, timing: CardVideoTiming = .standard) -> CardVideoPlan {
        let summitMark = summit.map { fraction(of: $0, along: recorded) }
        var frames: [CardVideoFrame] = []
        var previousKey: Double?
        for frame in 0..<timing.frameCount {
            let seconds = Double(frame) / Double(timing.fps)
            let key = timing.stillKey(at: seconds)
            frames.append(CardVideoFrame(
                progress: timing.progress(at: seconds),
                summit: summitMark.map { timing.appear(at: $0, seconds: seconds) } ?? 0,
                end: timing.appear(at: 1, seconds: seconds),
                repeatsPrevious: key != nil && key == previousKey))
            previousKey = key
        }
        return CardVideoPlan(fps: timing.fps, frames: frames)
    }

    /// How far along the recorded lines `point` is (its nearest vertex), as a share of their length.
    public static func fraction(of point: PlanePoint, along routes: [[PlanePoint]]) -> Double {
        func length(_ points: [PlanePoint]) -> Double {
            zip(points, points.dropFirst()).reduce(0) { $0 + hypot($1.1.x - $1.0.x, $1.1.y - $1.0.y) }
        }
        let total = routes.map(length).reduce(0, +)
        guard total > 0 else { return 0 }
        var walked = 0.0, best = (distance: Double.infinity, at: 0.0)
        for route in routes {
            for (index, vertex) in route.enumerated() {
                if index > 0 {
                    let a = route[index - 1]
                    walked += hypot(vertex.x - a.x, vertex.y - a.y)
                }
                let d = hypot(vertex.x - point.x, vertex.y - point.y)
                if d < best.distance { best = (d, walked) }
            }
        }
        return best.at / total
    }
}
