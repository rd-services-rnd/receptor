import SwiftUI
import Testing
@testable import Receptor

struct PageMarginsTests {
    @Test func aNarrowPageKeepsTheSystemMargins() {
        #expect(PageMargins.build(widthPt: 402, leadingSafePt: 0, trailingSafePt: 0) == .none)
        #expect(PageMargins.build(widthPt: 440, leadingSafePt: 0, trailingSafePt: 0) == .none)
    }

    @Test(arguments: [(CGFloat(0), CGFloat(0)), (62, 62), (320, 0)])
    func aWidePageIsCentred(leadingSafePt: CGFloat, trailingSafePt: CGFloat) {
        let margins = PageMargins.build(widthPt: 1_000, leadingSafePt: leadingSafePt, trailingSafePt: trailingSafePt)

        #expect(margins == PageMargins(leadingPt: 180, trailingPt: 180))
    }

    @Test func besideTheSideBarCardsEndWhereTheButtonsDo() {
        let outer = PageMargins.build(widthPt: 382, leadingSafePt: 0, trailingSafePt: 84)
        let inner = PageMargins.build(widthPt: 867, leadingSafePt: 0, trailingSafePt: 84)

        #expect(outer == PageMargins(leadingPt: 0, trailingPt: Dimens.inset))
        #expect(867 - inner.trailingPt == Dimens.readableWidth - Dimens.inset)
        #expect(inner.leadingPt == 0)
    }

    @Test func besideTheSideBarOnlyAListPullsTheButtonsToItsSide() {
        #expect(PageColumn.list.findActionAlignment(hasSideBar: true) == .leading)
        #expect(PageColumn.centred.findActionAlignment(hasSideBar: true) == .center)
        #expect(PageColumn.list.findActionAlignment(hasSideBar: false) == .center)
        #expect(PageColumn.centred.findActionAlignment(hasSideBar: false) == .center)
    }
}
