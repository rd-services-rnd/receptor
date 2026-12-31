import SwiftUI

struct OwnerRequestBanner: View {
    let title: String
    let symbolName: String
    var text: String?
    let id: String
    let reviewId: String
    var cancelId: String?
    let onReview: () -> Void
    var onCancel: (() -> Void)?

    var body: some View {
        VStack(alignment: .leading, spacing: Dimens.labelGap) {
            Label(title, systemImage: symbolName)
                .font(ReceptorType.bannerTitle)
                .foregroundStyle(ReceptorPalette.ask)
            if let text {
                Text(verbatim: text)
                    .font(ReceptorType.body)
                    .foregroundStyle(ReceptorPalette.text)
            }
            ViewThatFits(in: .horizontal) {
                HStack(spacing: Dimens.labelGap) { buttons }
                VStack(alignment: .leading, spacing: Dimens.labelGap) { buttons }
            }
        }
        .padding(Dimens.inset)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: Dimens.groupRadius).fill(ReceptorPalette.askBg))
        .overlay(RoundedRectangle(cornerRadius: Dimens.groupRadius).strokeBorder(ReceptorPalette.ask, lineWidth: Dimens.hairline))
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier(id)
    }

    @ViewBuilder
    private var buttons: some View {
        Button("Review", action: onReview)
            .buttonStyle(CapsuleButtonStyle(kind: .ink, isFullWidth: false))
            .accessibilityIdentifier(reviewId)
        if let onCancel {
            Button("Cancel", action: onCancel)
                .buttonStyle(CapsuleButtonStyle(kind: .outline, isFullWidth: false))
                .accessibilityIdentifier(cancelId ?? "")
        }
    }
}
