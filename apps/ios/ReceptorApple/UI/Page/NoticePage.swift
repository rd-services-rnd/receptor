import SwiftUI

struct NoticePage<Actions: View>: View {
    let symbolName: String
    let title: String
    var line: String?
    var background = ReceptorPalette.bg
    @ViewBuilder let actions: () -> Actions

    var body: some View {
        ScrollView {
            VStack(spacing: Dimens.section) {
                PageNotice(symbolName: symbolName, title: title, line: line)
                actions()
            }
            .padding(Dimens.inset)
            .frame(maxWidth: Dimens.readableWidth)
            .frame(maxWidth: .infinity)
        }
        .defaultScrollAnchor(.center, for: .alignment)
        .scrollBounceBehavior(.basedOnSize)
        .background(background)
        .moreBelow(background: background)
    }
}

extension NoticePage where Actions == EmptyView {
    init(symbolName: String, title: String, line: String? = nil) {
        self.init(symbolName: symbolName, title: title, line: line, actions: { EmptyView() })
    }
}

private struct PageNotice: View {
    let symbolName: String
    let title: String
    let line: String?

    var body: some View {
        VStack(spacing: Dimens.itemGap) {
            Image(systemName: symbolName)
                .font(ReceptorType.screenTitle)
                .foregroundStyle(ReceptorPalette.text2)
                .accessibilityHidden(true)
            Text(title)
                .font(ReceptorType.title)
                .foregroundStyle(ReceptorPalette.text)
                .accessibilityAddTraits(.isHeader)
            if let line {
                Text(line)
                    .font(ReceptorType.body)
                    .foregroundStyle(ReceptorPalette.text2)
            }
        }
        .multilineTextAlignment(.center)
    }
}
