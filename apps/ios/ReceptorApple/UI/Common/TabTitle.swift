import SwiftUI

struct TabTitle: ViewModifier {
    @Environment(\.rootLayout) private var layout
    let tab: AppTab

    func body(content: Content) -> some View {
        switch (layout, tab) {
        case (.tabs, _):
            content.brandTitle(tab.brandTitle)
        case (.sidebar, .home):
            content
                .navigationTitle(tab.title)
                .toolbarTitleDisplayMode(.inline)
                .toolbar(removing: .title)
        case (.sidebar, _):
            content
                .navigationTitle(tab.title)
                .toolbarTitleDisplayMode(.inline)
        }
    }
}

extension View {
    func tabTitle(_ tab: AppTab) -> some View {
        modifier(TabTitle(tab: tab))
    }
}
