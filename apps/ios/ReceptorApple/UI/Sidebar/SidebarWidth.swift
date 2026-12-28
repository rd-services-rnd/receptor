import SwiftUI

private struct SidebarWidth: ViewModifier {
    @Environment(\.dynamicTypeSize) private var textSize

    func body(content: Content) -> some View {
        if textSize.isAccessibilitySize {
            content.navigationSplitViewColumnWidth(Dimens.sidebarAtLargeText)
        } else {
            content
        }
    }
}

extension View {
    func sidebarWidth() -> some View {
        modifier(SidebarWidth())
    }
}
