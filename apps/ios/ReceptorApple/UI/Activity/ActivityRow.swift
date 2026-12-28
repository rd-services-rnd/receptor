import ReceptorCore
import SwiftUI

struct ActivityRow: View {
    let line: ActivityLine
    let time: String
    var isWhoShown = true
    @Environment(\.dynamicTypeSize) private var textSize

    var body: some View {
        Group {
            if textSize.isAccessibilitySize {
                VStack(alignment: .leading, spacing: Dimens.labelGap) {
                    HStack(alignment: .firstTextBaseline) {
                        symbol
                        Spacer(minLength: Dimens.labelGap)
                        timeText
                    }
                    words
                }
            } else {
                HStack(alignment: .firstTextBaseline, spacing: Dimens.itemGap) {
                    symbol.frame(width: Dimens.icon)
                    words
                    Spacer(minLength: Dimens.labelGap)
                    timeText
                }
            }
        }
        .accessibilityElement(children: .combine)
    }

    private var symbol: some View {
        Image(systemName: line.symbolName)
            .font(ReceptorType.body)
            .foregroundStyle(line.isWorthALook ? ReceptorPalette.danger : ReceptorPalette.text)
            .accessibilityHidden(true)
    }

    private var words: some View {
        TwoLineText(title: line.title, detail: line.buildSubtitle(isWhoShown: isWhoShown))
    }

    private var timeText: some View {
        Text(time)
            .font(ReceptorType.countdown)
            .foregroundStyle(ReceptorPalette.text2)
            .multilineTextAlignment(.trailing)
            .layoutPriority(1)
    }
}
