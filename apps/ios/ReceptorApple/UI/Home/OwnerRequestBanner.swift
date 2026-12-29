import ReceptorCore
import SwiftUI

struct OwnerRequestBanner: View {
    let title: String
    let symbolName: String
    let words: RequestWords
    let id: String
    let reviewId: String
    let onReview: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: Dimens.labelGap) {
            Label(title, systemImage: symbolName)
                .font(ReceptorType.bannerTitle)
                .foregroundStyle(ReceptorPalette.ask)
            Text(verbatim: words.quoted)
                .font(ReceptorType.body)
                .foregroundStyle(ReceptorPalette.text)
            Button("Review", action: onReview)
                .buttonStyle(CapsuleButtonStyle(kind: .ink, isFullWidth: false))
                .accessibilityIdentifier(reviewId)
        }
        .padding(Dimens.inset)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: Dimens.groupRadius).fill(ReceptorPalette.askBg))
        .overlay(RoundedRectangle(cornerRadius: Dimens.groupRadius).strokeBorder(ReceptorPalette.ask, lineWidth: Dimens.hairline))
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier(id)
    }
}
