import SwiftUI

struct RequestBanner: View {
    let ask: CommandAsk
    let onReview: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: Dimens.labelGap) {
            ViewThatFits(in: .horizontal) {
                HStack {
                    title
                    Spacer(minLength: Dimens.labelGap)
                    review
                }
                VStack(alignment: .leading, spacing: Dimens.labelGap) {
                    title
                    review
                }
            }
            Text(verbatim: "\(ask.title).")
                .font(ReceptorType.body)
                .foregroundStyle(ReceptorPalette.text)
        }
        .padding(Dimens.inset)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: Dimens.groupRadius).fill(ReceptorPalette.askBg))
        .overlay(RoundedRectangle(cornerRadius: Dimens.groupRadius).strokeBorder(ReceptorPalette.ask, lineWidth: Dimens.hairline))
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier(ScreenIds.requestBanner)
    }

    private var title: some View {
        Label("Request waiting", systemImage: "questionmark.circle")
            .font(ReceptorType.bannerTitle)
            .foregroundStyle(ReceptorPalette.ask)
    }

    private var review: some View {
        Button("Review", action: onReview)
            .buttonStyle(CapsuleButtonStyle(kind: .ink, isFullWidth: false))
            .accessibilityIdentifier(ScreenIds.requestReview)
    }
}
