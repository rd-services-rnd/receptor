import ReceptorCore
import SwiftUI

struct SetupBanner: View {
    let progress: SetupProgress
    let onContinue: () -> Void
    let onPickQuestion: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: Dimens.labelGap) {
            HStack(spacing: Dimens.labelGap) {
                ReceptorMark(size: Dimens.icon)
                Text("Finish setting up")
                    .font(ReceptorType.rowTitle)
                    .foregroundStyle(ReceptorPalette.text)
            }
            if let question = progress.question {
                Text("“\(question.text)”")
                    .font(ReceptorType.second)
                    .foregroundStyle(ReceptorPalette.text2)
            }
            ViewThatFits(in: .horizontal) {
                HStack(spacing: Dimens.itemGap) { buttons }
                VStack(alignment: .leading, spacing: Dimens.itemGap) { buttons }
            }
        }
        .padding(Dimens.inset)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: Dimens.groupRadius).fill(ReceptorPalette.surface))
        .overlay(RoundedRectangle(cornerRadius: Dimens.groupRadius).strokeBorder(ReceptorPalette.edge, lineWidth: Dimens.hairline))
    }

    @ViewBuilder
    private var buttons: some View {
        if progress.isStarted {
            Button("Continue", action: onContinue)
                .buttonStyle(PillButtonStyle())
                .accessibilityIdentifier(ScreenIds.homeSetup)
        }
        Button("Pick a question", action: onPickQuestion)
            .buttonStyle(PillButtonStyle())
            .accessibilityIdentifier(ScreenIds.homePickQuestion)
    }
}
