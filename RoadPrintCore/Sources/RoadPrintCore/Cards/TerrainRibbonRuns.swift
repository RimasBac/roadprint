import Foundation

/// The Terrain card's ribbon as drawable runs (drawn by iOS App/Share/TerrainCardView.swift and by Android; moved
/// here so both apps draw the same runs, docs/adr/0009-shared-feature-architecture.md §3.5). A point is on the
/// ribbon unless it is a gap with no altitude. Two consecutive on-ribbon points are joined by a solid line (the
/// x-ray dash when the second is hidden), unless the second starts a gap or points were skipped between them:
/// then a straight dotted link joins them.
public struct TerrainRibbonRuns: Sendable, Equatable {
    public var visible: [[CardPoint]]
    public var hidden: [[CardPoint]]
    public var gaps: [[CardPoint]]

    public init(_ points: [TerrainRibbonPoint]) {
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
            if prev.index == index - 1, !point.gap {
                if current.isEmpty || currentHidden != point.hidden {
                    flush()
                    current = [prev.point.position]
                    currentHidden = point.hidden
                }
                current.append(point.position)
            } else {
                flush()
                gaps.append([prev.point.position, point.position])
            }
        }
        flush()
        self.visible = visible
        self.hidden = hidden
        self.gaps = gaps
    }
}
