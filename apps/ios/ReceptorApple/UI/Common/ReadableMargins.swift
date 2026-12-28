import SwiftUI

struct ReadableMargins: ViewModifier {
    @State private var margins = PageMargins.none

    func body(content: Content) -> some View {
        content
            .safeAreaPadding(.leading, margins.leadingPt)
            .safeAreaPadding(.trailing, margins.trailingPt)
            .onGeometryChange(for: PageMargins.self) { proxy in
                PageMargins.build(
                    widthPt: proxy.size.width,
                    leadingSafePt: proxy.safeAreaInsets.leading,
                    trailingSafePt: proxy.safeAreaInsets.trailing
                )
            } action: { built in
                margins = built
            }
    }
}

extension View {
    func readableMargins() -> some View {
        modifier(ReadableMargins())
    }
}
