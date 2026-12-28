import SwiftUI

struct ScrollReach: Equatable {
    static let none = ScrollReach(hiddenBelowPt: 0, nextTopPt: 0)
    static let settledPt: CGFloat = 1
    static let pageShare: CGFloat = 0.75

    let hiddenBelowPt: CGFloat
    let nextTopPt: CGFloat

    var hasMore: Bool {
        hiddenBelowPt > Self.settledPt
    }

    static func build(offsetPt: CGFloat, contentPt: CGFloat, visiblePt: CGFloat, topInsetPt: CGFloat) -> ScrollReach {
        let topPt = offsetPt + topInsetPt
        let lastTopPt = contentPt - visiblePt
        return ScrollReach(
            hiddenBelowPt: max(0, lastTopPt - topPt),
            nextTopPt: min(lastTopPt, topPt + visiblePt * pageShare)
        )
    }

    static func build(_ geometry: ScrollGeometry) -> ScrollReach {
        build(
            offsetPt: geometry.contentOffset.y,
            contentPt: geometry.contentSize.height,
            visiblePt: geometry.containerSize.height,
            topInsetPt: geometry.contentInsets.top
        )
    }
}
