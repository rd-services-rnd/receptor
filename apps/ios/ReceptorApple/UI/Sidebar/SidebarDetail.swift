import SwiftUI

struct SidebarDetail: View {
    let item: SidebarItem
    let actions: HomeActions
    @State private var path = NavigationPath()

    var body: some View {
        switch item {
        case .tab(.home):
            HomeTab(actions: actions)
        case .tab(.abilities):
            AbilitiesStack()
        case .tab(.activity):
            ActivityStack()
        case .agent(let id):
            homeStack { AgentView(agentId: id, open: $0) }
        case .connect:
            homeStack { _ in ConnectView() }
        case .settings:
            homeStack { _ in SettingsView() }
        }
    }

    private func homeStack<Root: View>(@ViewBuilder _ root: @escaping (@escaping (HomeRoute) -> Void) -> Root) -> some View {
        HomeStack(actions: actions, path: $path, root: root)
    }
}
