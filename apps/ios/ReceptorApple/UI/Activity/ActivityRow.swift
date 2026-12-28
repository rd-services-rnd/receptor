import ReceptorCore
import SwiftUI

struct ActivityRow: View {
    let entry: AuditEntry
    let line: ActivityLine
    var isWhoShown = true
    @Environment(\.dynamicTypeSize) private var textSize

    var body: some View {
        Group {
            if textSize.isAccessibilitySize {
                VStack(alignment: .leading, spacing: Dimens.labelGap) {
                    HStack(alignment: .firstTextBaseline) {
                        symbol
                        Spacer(minLength: Dimens.labelGap)
                        time
                    }
                    words
                }
            } else {
                HStack(alignment: .firstTextBaseline, spacing: Dimens.itemGap) {
                    symbol.frame(width: Dimens.icon)
                    words
                    Spacer(minLength: Dimens.labelGap)
                    time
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

    private var time: some View {
        Text(TimeText.buildClock(entry.ts))
            .font(ReceptorType.countdown)
            .foregroundStyle(ReceptorPalette.text2)
    }
}
