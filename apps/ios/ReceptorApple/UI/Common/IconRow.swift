import SwiftUI

struct IconRow: View {
    let symbolName: String
    let title: String
    var detail: String?
    var iconAlignment = VerticalAlignment.center

    var body: some View {
        IconBeside(symbolName: symbolName, alignment: iconAlignment) {
            TwoLineText(title: title, detail: detail)
        }
    }
}

struct IconBeside<Content: View>: View {
    let symbolName: String
    var alignment = VerticalAlignment.center
    @ViewBuilder let content: () -> Content

    var body: some View {
        MarkBeside(alignment: alignment) {
            Image(systemName: symbolName)
                .font(ReceptorType.body)
                .foregroundStyle(ReceptorPalette.text)
                .accessibilityHidden(true)
        } content: {
            content()
        }
    }
}

struct MarkBeside<Mark: View, Content: View>: View {
    var alignment = VerticalAlignment.center
    @ViewBuilder let mark: () -> Mark
    @ViewBuilder let content: () -> Content
    @Environment(\.dynamicTypeSize) private var textSize

    var body: some View {
        let layout = textSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: Dimens.labelGap))
            : AnyLayout(HStackLayout(alignment: alignment, spacing: Dimens.itemGap))
        layout {
            mark()
                .frame(width: textSize.isAccessibilitySize ? nil : Dimens.icon)
            content()
        }
    }
}

struct TwoLineText: View {
    let title: String
    var detail: String?

    var body: some View {
        VStack(alignment: .leading, spacing: Dimens.unit) {
            Text(title)
                .font(ReceptorType.body)
                .foregroundStyle(ReceptorPalette.text)
            if let detail {
                Text(detail)
                    .font(ReceptorType.second)
                    .foregroundStyle(ReceptorPalette.text2)
            }
        }
    }
}
