import SwiftUI
import Testing
import UIKit
@testable import Receptor

@MainActor
struct MatchChoicesTests {
    private static let phoneWidthPt: CGFloat = 362

    private func measureHeightPt(_ choices: [String], widthPt: CGFloat, textSize: DynamicTypeSize) -> CGFloat {
        let view = MatchChoices(choices: choices) { _ in }.dynamicTypeSize(textSize)
        return UIHostingController(rootView: view)
            .sizeThatFits(in: CGSize(width: widthPt, height: CGFloat.greatestFiniteMagnitude))
            .height
    }

    @Test func theLargestTextKeepsEachNumberOnOneLine() {
        let oneNumberPt = measureHeightPt(["47"], widthPt: 1_600, textSize: .accessibility5)
        let allPt = measureHeightPt(["47", "18", "63"], widthPt: Self.phoneWidthPt, textSize: .accessibility5)
        #expect(allPt == oneNumberPt * 3 + Dimens.itemGap * 2)
    }

    @Test func theUsualTextKeepsTheNumbersInOneRow() {
        let oneNumberPt = measureHeightPt(["47"], widthPt: 1_600, textSize: .large)
        #expect(measureHeightPt(["47", "18", "63"], widthPt: Self.phoneWidthPt, textSize: .large) == oneNumberPt)
    }
}
