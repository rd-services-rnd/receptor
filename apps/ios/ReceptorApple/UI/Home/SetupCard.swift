import ReceptorCore
import SwiftUI

struct SetupCard: View {
    @Environment(\.dynamicTypeSize) private var textSize
    let attempt: SetupAttempt
    let onContinue: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: Dimens.labelGap) {
            HStack(spacing: Dimens.labelGap) {
                if !textSize.isAccessibilitySize {
                    ReceptorMark(size: Dimens.icon)
                }
                Text(attempt.cardTitle)
                    .font(ReceptorType.rowTitle)
                    .foregroundStyle(ReceptorPalette.text)
                    .fixedSize(horizontal: false, vertical: true)
            }
            if let question = attempt.question {
                Text("“\(question.text)”")
                    .font(ReceptorType.second)
                    .foregroundStyle(ReceptorPalette.text2)
                    .fixedSize(horizontal: false, vertical: true)
            }
            Button("Continue", action: onContinue)
                .buttonStyle(PillButtonStyle())
                .accessibilityIdentifier(ScreenIds.homeSetup)
        }
        .padding(Dimens.inset)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: Dimens.groupRadius).fill(ReceptorPalette.surface))
        .overlay(RoundedRectangle(cornerRadius: Dimens.groupRadius).strokeBorder(ReceptorPalette.edge, lineWidth: Dimens.hairline))
    }
}
