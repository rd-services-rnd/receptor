import CoreGraphics
import Testing
@testable import Receptor

@MainActor
struct FirstRunMarkTests {
    @Test func aRoomyScreenShowsTheMarkAtItsFullSize() {
        #expect(FirstRunMark.fitSidePt(in: CGSize(width: 361, height: 420)) == Dimens.consentMark)
    }

    @Test func theMarkShrinksToTheSpaceTheTextLeaves() {
        #expect(FirstRunMark.fitSidePt(in: CGSize(width: 361, height: 60)) == 60)
    }

    @Test func aMarkTooSmallToReadIsLeftOut() {
        #expect(FirstRunMark.fitSidePt(in: CGSize(width: 361, height: Dimens.consentMarkSmallest)) == Dimens.consentMarkSmallest)
        #expect(FirstRunMark.fitSidePt(in: CGSize(width: 361, height: Dimens.consentMarkSmallest - 1)) == 0)
    }

    @Test func theMarkGivesUpAllItsSpaceBeforeTheScreenScrolls() {
        #expect(FirstRunMark.fitSidePt(in: CGSize(width: 361, height: 0)) == 0)
    }
}
