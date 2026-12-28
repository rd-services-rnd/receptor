import CoreGraphics
import Testing
@testable import Receptor

struct ScrollReachTests {
    private func build(offsetPt: CGFloat, contentPt: CGFloat = 1_000) -> ScrollReach {
        ScrollReach.build(offsetPt: offsetPt, contentPt: contentPt, visiblePt: 400, topInsetPt: 50)
    }

    @Test func contentBehindTheButtonsCountsAsMoreBelow() {
        #expect(build(offsetPt: -50, contentPt: 420).hiddenBelowPt == 20)
        #expect(build(offsetPt: -50, contentPt: 420).hasMore)
    }

    @Test func contentThatFitsHasNothingBelow() {
        #expect(!build(offsetPt: -50, contentPt: 400).hasMore)
    }

    @Test func theEndHasNothingBelow() {
        #expect(build(offsetPt: 549).hiddenBelowPt == 1)
        #expect(!build(offsetPt: 550).hasMore)
        #expect(!build(offsetPt: 580).hasMore)
    }

    @Test func eachStepKeepsPartOfWhatWasOnScreen() {
        #expect(build(offsetPt: -50).nextTopPt == 300)
    }

    @Test func theLastStepReachesTheEndUnderANavigationBar() {
        #expect(build(offsetPt: 400).nextTopPt == 600)
    }
}
