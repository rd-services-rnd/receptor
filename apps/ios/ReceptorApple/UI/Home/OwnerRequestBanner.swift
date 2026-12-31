import SwiftUI

struct OwnerRequestBanner: View {
    @Environment(\.dynamicTypeSize) private var textSize
    let title: String
    let symbolName: String
    var text: String?
    var question: String?
    let id: String
    let reviewId: String
    var cancelId: String?
    let onReview: () -> Void
    var onCancel: (() -> Void)?

    var body: some View {
        VStack(alignment: .leading, spacing: Dimens.labelGap) {
            heading
                .font(ReceptorType.bannerTitle)
                .foregroundStyle(ReceptorPalette.ask)
                .fixedSize(horizontal: false, vertical: true)
            if let text {
                Text(verbatim: text)
                    .font(ReceptorType.body)
                    .foregroundStyle(ReceptorPalette.text)
                    .fixedSize(horizontal: false, vertical: true)
            }
            if let question {
                Text(verbatim: question)
                    .font(ReceptorType.second)
                    .foregroundStyle(ReceptorPalette.text2)
                    .fixedSize(horizontal: false, vertical: true)
            }
            ViewThatFits(in: .horizontal) {
                HStack(spacing: Dimens.labelGap) { buttons }
                VStack(alignment: .leading, spacing: Dimens.labelGap) { buttons }
            }
        }
        .multilineTextAlignment(.leading)
        .padding(Dimens.inset)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: Dimens.groupRadius).fill(ReceptorPalette.askBg))
        .overlay(RoundedRectangle(cornerRadius: Dimens.groupRadius).strokeBorder(ReceptorPalette.ask, lineWidth: Dimens.hairline))
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier(id)
    }

    @ViewBuilder
    private var heading: some View {
        if textSize.isAccessibilitySize {
            Text(verbatim: title)
        } else {
            Label(title, systemImage: symbolName)
        }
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
