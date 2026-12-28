import SwiftUI
import Testing
import UIKit
@testable import Receptor

@MainActor
struct EqualWidthRowTests {
    private static let widePt: CGFloat = 2_000

    private struct StopButtons: View {
        var body: some View {
            ViewThatFits(in: .horizontal) {
                EqualWidthRow(spacingPt: Dimens.itemGap) { buttons }
                VStack(spacing: Dimens.labelGap) { buttons }
            }
        }

        @ViewBuilder
        private var buttons: some View {
            Button("Pause") {}.buttonStyle(CapsuleButtonStyle(kind: .tonal))
            Button("Disconnect") {}.buttonStyle(CapsuleButtonStyle(kind: .destructive))
        }
    }

    private func measurePt(_ view: some View, widthPt: CGFloat = widePt) -> CGSize {
        UIHostingController(rootView: view.dynamicTypeSize(.accessibility5))
            .sizeThatFits(in: CGSize(width: widthPt, height: .greatestFiniteMagnitude))
    }

    @Test func theButtonsStackWhenTheLongerWordNeedsMoreThanHalfTheRow() {
        let word = measurePt(Button("Disconnect") {}.buttonStyle(CapsuleButtonStyle(kind: .destructive, isFullWidth: false)))
        let bothPt = word.width * 2 + Dimens.itemGap
        #expect(measurePt(StopButtons(), widthPt: bothPt - 1).height == word.height * 2 + Dimens.labelGap)
        #expect(measurePt(StopButtons(), widthPt: bothPt + 1).height == word.height)
    }
}
