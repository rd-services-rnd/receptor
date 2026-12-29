import SwiftUI

struct ListDetailTab<Item: Equatable, Sidebar: View, Detail: View>: View {
    @Environment(\.horizontalSizeClass) private var sizeClass
    let selection: Item?
    @ViewBuilder let list: () -> Sidebar
    @ViewBuilder let detail: () -> Detail
    @State private var columns = NavigationSplitViewVisibility.all
    @State private var isBackButtonRedrawing = false

    var body: some View {
        NavigationSplitView(columnVisibility: $columns) {
            list().sidebarWidth()
        } detail: {
            detail().navigationBarBackButtonHidden(isBackButtonRedrawing)
        }
        .environment(\.isBesideDetail, sizeClass == .regular)
        .onChange(of: selection) { arrangeColumns() }
        .onChange(of: sizeClass) { redrawBackButton() }
        .onGeometryChange(for: CGFloat.self, of: \.size.width) { _ in arrangeColumnsAfterLayout() }
    }

    private func redrawBackButton() {
        isBackButtonRedrawing = true
        Task { isBackButtonRedrawing = false }
    }

    private func arrangeColumnsAfterLayout() {
        Task { arrangeColumns() }
    }

    private func arrangeColumns() {
        columns = selection == nil ? .all : .automatic
    }
}

extension EnvironmentValues {
    @Entry var isBesideDetail = false
}

struct SelectableRowBackground: ViewModifier {
    @Environment(\.isBesideDetail) private var isBesideDetail
    let isSelected: Bool

    func body(content: Content) -> some View {
        content.listRowBackground(isSelected && isBesideDetail ? ReceptorPalette.tonal : ReceptorPalette.surface)
    }
}

extension View {
    func selectableRowBackground(isSelected: Bool) -> some View {
        modifier(SelectableRowBackground(isSelected: isSelected))
    }
}
