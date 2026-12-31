import SwiftUI

enum ProblemTone {
    case danger
    case ask
    case calm

    var titleColour: Color {
        switch self {
        case .danger: ReceptorPalette.danger
        case .ask: ReceptorPalette.ask
        case .calm: ReceptorPalette.text
        }
    }

    var background: Color {
        switch self {
        case .danger: ReceptorPalette.dangerBg
        case .ask: ReceptorPalette.askBg
        case .calm: ReceptorPalette.surface
        }
    }

    var edge: Color {
        switch self {
        case .danger, .ask: .clear
        case .calm: ReceptorPalette.edge
        }
    }
}

struct ProblemCard<Actions: View>: View {
    let title: String
    var text: String?
    let tone: ProblemTone
    @ViewBuilder let actions: Actions

    var body: some View {
        VStack(alignment: .leading, spacing: Dimens.labelGap) {
            Text(verbatim: title)
                .font(ReceptorType.bannerTitle)
                .foregroundStyle(tone.titleColour)
                .fixedSize(horizontal: false, vertical: true)
            if let text {
                Text(verbatim: text)
                    .font(ReceptorType.body)
                    .foregroundStyle(ReceptorPalette.text)
                    .fixedSize(horizontal: false, vertical: true)
            }
            ViewThatFits(in: .horizontal) {
                HStack(spacing: Dimens.labelGap) { actions }
                VStack(alignment: .leading, spacing: Dimens.labelGap) { actions }
            }
            .buttonStyle(PillButtonStyle())
        }
        .padding(Dimens.inset)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: Dimens.groupRadius).fill(tone.background))
        .overlay(RoundedRectangle(cornerRadius: Dimens.groupRadius).strokeBorder(tone.edge, lineWidth: Dimens.hairline))
    }
}

extension ProblemCard {
    init(words: ProblemWords, tone: ProblemTone, @ViewBuilder actions: () -> Actions) {
        self.init(title: words.title, text: words.text, tone: tone, actions: actions)
    }
}
