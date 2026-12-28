import SwiftUI

struct BottomActions<Content: View>: View {
    var background = ReceptorPalette.bg
    @ViewBuilder let content: () -> Content
    @State private var hasSideBar = false

    var body: some View {
        VStack(spacing: Dimens.labelGap) {
            content()
        }
        .padding(.horizontal, Dimens.inset)
        .padding(.vertical, Dimens.labelGap)
        .frame(maxWidth: Dimens.readableWidth)
        .frame(maxWidth: .infinity, alignment: hasSideBar ? .leading : .center)
        .background(background)
        .onGeometryChange(for: Bool.self) { proxy in
            PageMargins.hasSideBar(
                leadingSafePt: proxy.safeAreaInsets.leading,
                trailingSafePt: proxy.safeAreaInsets.trailing
            )
        } action: { isBeside in
            hasSideBar = isBeside
        }
    }
}
