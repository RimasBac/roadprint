import Foundation
import Testing
@testable import RoadPrintCore

// The share-card video's motion: the same numbers as iOS App/Share/CardVideo.swift.

@Test func standardTimingIsFiveSecondsAtThirtyFrames() {
    let t = CardVideoTiming.standard
    #expect(t.fps == 30 && t.hold == 0.2 && t.draw == 2.8 && t.end == 2.0 && t.fade == 0.25)
    #expect(abs(t.duration - 5) < 1e-12)
    #expect(t.frameCount == 150)
}

@Test func progressHoldsThenEasesOutThenStays() {
    let t = CardVideoTiming.standard
    #expect(t.progress(at: 0) == 0)
    #expect(t.progress(atFrame: 6) == 0)
    #expect(t.progress(at: 3.0) == 1)
    #expect(t.progress(atFrame: 149) == 1)
    // Halfway through the draw: 1 − 0.5³.
    #expect(abs(t.progress(at: 0.2 + 1.4) - 0.875) < 1e-12)
    #expect(CardVideoTiming.eased(-1) == 0 && CardVideoTiming.eased(2) == 1)
    var last = 0.0
    for frame in 0..<t.frameCount {
        let p = t.progress(atFrame: frame)
        #expect(p >= last)
        last = p
    }
}

@Test func timeAtProgressInvertsTheEase() {
    let t = CardVideoTiming.standard
    #expect(t.time(atProgress: 0) == 0.2)
    #expect(t.time(atProgress: 1) == 3.0)
    for p in [0.1, 0.25, 0.5, 0.875, 0.99] {
        let seconds = t.time(atProgress: p)
        #expect(abs(seconds - (0.2 + 2.8 * (1 - cbrt(1 - p)))) < 1e-12)
        #expect(abs(t.progress(at: seconds) - p) < 1e-9)
    }
}

@Test func marksFadeInAQuarterSecondAfterTheTip() {
    let t = CardVideoTiming.standard
    #expect(t.appear(at: 0.5, seconds: nil) == 1)
    let reached = t.time(atProgress: 0.5)
    #expect(t.appear(at: 0.5, seconds: reached - 0.01) == 0)
    #expect(abs(t.appear(at: 0.5, seconds: reached + 0.125) - 0.5) < 1e-9)
    #expect(t.appear(at: 0.5, seconds: reached + 0.25) == 1)
    #expect(t.appear(at: 1, seconds: 3.1) > 0 && t.appear(at: 1, seconds: 3.1) < 1)
    #expect(t.stillKey(at: 0.1) == -1)
    #expect(t.stillKey(at: 1) == nil)
    #expect(t.stillKey(at: 3.25) == -2)
}

@Test func fractionIsTheNearestVertexShareOfTheLength() {
    let a = [PlanePoint(x: 0, y: 0), PlanePoint(x: 10, y: 0)]
    let b = [PlanePoint(x: 20, y: 0), PlanePoint(x: 30, y: 0), PlanePoint(x: 40, y: 0)]
    #expect(CardVideoPlan.fraction(of: PlanePoint(x: 31, y: 2), along: [a, b]) == 20.0 / 30.0)
    #expect(CardVideoPlan.fraction(of: PlanePoint(x: 0, y: 0), along: [a, b]) == 0)
    #expect(CardVideoPlan.fraction(of: PlanePoint(x: 5, y: 5), along: []) == 0)
}

@Test func planDrawsEachStillFrameOnce() {
    let plan = CardVideoPlan.make(recorded: [[PlanePoint(x: 0, y: 0), PlanePoint(x: 50, y: 0), PlanePoint(x: 100, y: 0)]],
                                  summit: PlanePoint(x: 50, y: 1))
    #expect(plan.fps == 30 && plan.frames.count == 150)
    // The empty map (frames 0–6) and the finished card (from 3.25 s, frame 98) are drawn once each.
    #expect(!plan.frames[0].repeatsPrevious)
    #expect(plan.frames[1...6].allSatisfy { $0.repeatsPrevious })
    #expect(!plan.frames[7].repeatsPrevious && !plan.frames[97].repeatsPrevious && !plan.frames[98].repeatsPrevious)
    #expect(plan.frames[99...].allSatisfy { $0.repeatsPrevious })
    #expect(plan.frames.filter { !$0.repeatsPrevious }.count == 150 - 6 - 51)
    let last = plan.frames[149]
    #expect(last.progress == 1 && last.summit == 1 && last.end == 1)
    #expect(plan.frames[0].summit == 0 && plan.frames[0].end == 0)
    // The summit sits halfway: it starts to show once the tip is past it, the end only at the end.
    let first = plan.frames.firstIndex { $0.summit > 0 } ?? -1
    #expect(plan.frames[first].progress > 0.5)
    #expect(plan.frames[first - 1].progress <= 0.5 + 1e-9)
    #expect(plan.frames.firstIndex { $0.end > 0 } == 91)
    #expect(CardVideoPlan.make(scene: nil).frames.allSatisfy { $0.summit == 0 })
}
