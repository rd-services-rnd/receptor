import SwiftUI

struct RootSidebar: View {
    @Environment(AddressModel.self) private var address
    @Binding var tab: AppTab
    let actions: HomeActions
    @State private var selection: SidebarItem? = .tab(.home)
    @State private var columns = NavigationSplitViewVisibility.all
    @State private var isPauseChooserShown = false

    var body: some View {
        NavigationSplitView(columnVisibility: $columns) {
            SidebarList(selection: $selection) { isPauseChooserShown = true }
                .sidebarWidth()
        } detail: {
            SidebarDetail(item: selection ?? .tab(.home), actions: actions)
                .id(selection)
        }
        .navigationSplitViewStyle(.balanced)
        .sheet(isPresented: $isPauseChooserShown) {
            PauseChooserSheet()
        }
        .onChange(of: tab, initial: true) { _, newTab in
            selection = .tab(newTab)
        }
        .onChange(of: address.returnRoute) { _, route in
            if case .firstQuestion = route { selection = .tab(.home) }
        }
        .onHomeOpening {
            isPauseChooserShown = false
            selection = .tab(.home)
        }
        .onChange(of: selection) { _, item in
            if case .tab(let newTab) = item {
                tab = newTab
            }
        }
    }
}
