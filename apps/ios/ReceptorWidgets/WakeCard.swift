import ActivityKit
import ReceptorCore
import SwiftUI
import WidgetKit

struct WakeCard: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: WakeAttributes.self) { context in
            WakeCardView(text: Self.buildText(context))
        } dynamicIsland: { context in
            let text = Self.buildText(context)
            return DynamicIsland {
                DynamicIslandExpandedRegion(.bottom) {
                    WakeCardWords(text: text)
                }
                DynamicIslandExpandedRegion(.leading) {
                    ReceptorMark(size: Dimens.icon)
                }
            } compactLeading: {
                ReceptorMark(size: Dimens.icon)
            } compactTrailing: {
                WakeCardSymbol(ability: text.ability)
            } minimal: {
                ReceptorMark(size: Dimens.icon)
            }
            .contentMargins(.horizontal, Dimens.pill, for: .expanded)
            .contentMargins(.bottom, Dimens.section, for: .expanded)
        }
    }

    @MainActor
    private static func buildText(_ context: ActivityViewContext<WakeAttributes>) -> WakeCardText {
        .build(
            context.state,
            isStale: context.isStale,
            deviceName: DeviceWord.model
        )
    }
}

struct WakeCardView: View {
    let text: WakeCardText

    var body: some View {
        HStack(spacing: Dimens.itemGap) {
            ReceptorMark(size: Dimens.pill)
            WakeCardWords(text: text)
        }
        .padding(Dimens.inset)
        .background(ReceptorPalette.surface)
    }
}

struct WakeCardWords: View {
    let text: WakeCardText

    private static let smallestTextScale: CGFloat = 0.6
    private static let titleLines = 3

    var body: some View {
        VStack(alignment: .leading, spacing: Dimens.unit) {
            Text(text.title)
                .font(ReceptorType.rowTitle)
                .foregroundStyle(ReceptorPalette.text)
                .lineLimit(Self.titleLines)
            if let ability = text.ability {
                Label(ability.label, systemImage: ability.symbolName)
                    .font(ReceptorType.second)
                    .foregroundStyle(ReceptorPalette.text2)
                    .lineLimit(1)
            }
            if let hint = text.hint {
                Text(hint)
                    .font(ReceptorType.second)
                    .foregroundStyle(ReceptorPalette.text2)
            }
        }
        .minimumScaleFactor(Self.smallestTextScale)
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

struct WakeCardSymbol: View {
    let ability: IosAbility?

    var body: some View {
        if let ability {
            Image(systemName: ability.symbolName)
                .foregroundStyle(ReceptorPalette.text)
                .accessibilityLabel(ability.label)
        }
    }
}
