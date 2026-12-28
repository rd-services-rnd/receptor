import SwiftUI

struct MatchChoices: View {
    let choices: [String]
    let onChoose: (String) -> Void

    var body: some View {
        ViewThatFits(in: .horizontal) {
            HStack(spacing: Dimens.itemGap) { buttons }
            VStack(spacing: Dimens.itemGap) { buttons }
        }
    }

    private var buttons: some View {
        ForEach(choices, id: \.self) { choice in
            Button {
                onChoose(choice)
            } label: {
                Text(choice)
                    .font(ReceptorType.matchNumber)
                    .lineLimit(1)
            }
            .buttonStyle(CapsuleButtonStyle(kind: .tonal))
            .accessibilityIdentifier(ScreenIds.matchChoice(choice))
        }
    }
}
