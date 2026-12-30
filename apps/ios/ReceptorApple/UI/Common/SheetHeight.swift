import SwiftUI

private struct SheetHeight: ViewModifier {
    @Environment(\.rootLayout) private var layout
    let first: PresentationDetent
    @State private var contentPt: CGFloat?

    func body(content: Content) -> some View {
        content
            .onScrollGeometryChange(for: CGFloat.self) { geometry in
                geometry.contentSize.height + geometry.contentInsets.top + geometry.contentInsets.bottom
            } action: { _, heightPt in
                contentPt = heightPt
            }
            .presentationDetents(layout == .sidebar ? [.large] : [contentPt.map { .height($0) } ?? first])
    }
}

extension View {
    func sheetAsTallAsContent(first: PresentationDetent = .medium) -> some View {
        modifier(SheetHeight(first: first))
    }
}
