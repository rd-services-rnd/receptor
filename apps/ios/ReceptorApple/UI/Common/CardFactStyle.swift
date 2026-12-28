import SwiftUI

struct CardFactStyle: LabeledContentStyle {
    @Environment(\.dynamicTypeSize) private var textSize

    func makeBody(configuration: Configuration) -> some View {
        let layout = textSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: Dimens.unit))
            : AnyLayout(HStackLayout(spacing: Dimens.itemGap))
        layout {
            configuration.label
                .foregroundStyle(ReceptorPalette.text)
            if !textSize.isAccessibilitySize {
                Spacer(minLength: 0)
            }
            configuration.content
                .foregroundStyle(ReceptorPalette.text2)
        }
        .font(ReceptorType.body)
        .accessibilityElement(children: .combine)
    }
}
