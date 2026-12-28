import SwiftUI

struct SidebarList: View {
    @Environment(OwnerModel.self) private var model
    @Binding var selection: SidebarItem?
    let onPause: () -> Void

    var body: some View {
        let nowMs = TimeText.nowMs()
        List(selection: $selection) {
            Section {
                ForEach(AppTab.allCases, id: \.self) { tab in
                    Label(tab.title, systemImage: tab.symbolName)
                        .tag(SidebarItem.tab(tab))
                        .accessibilityIdentifier(ScreenIds.sidebarTab(tab.title))
                }
            }
            Section {
                ForEach(model.agents) { agent in
                    AgentRow(agent: agent, isPausedEverywhere: model.state.pause.isPaused, nowMs: nowMs)
                        .tag(SidebarItem.agent(agent.id))
                        .accessibilityIdentifier(ScreenIds.agentRow(agent.id))
                }
                Label("Connect an agent", systemImage: "plus")
                    .tag(SidebarItem.connect)
                    .accessibilityIdentifier(ScreenIds.homeConnect)
            } header: {
                SectionTitle(title: "Agents")
            }
            Section {
                Label("Settings", systemImage: "gearshape")
                    .tag(SidebarItem.settings)
                    .accessibilityIdentifier(ScreenIds.homeSettings)
                if !model.state.pause.isPaused {
                    Button(action: onPause) {
                        Label("Pause", systemImage: "pause")
                    }
                    .accessibilityIdentifier(ScreenIds.sidebarPause)
                }
            } header: {
                SectionTitle(title: "Manage")
            }
        }
        .listStyle(.sidebar)
        .tint(ReceptorPalette.tonal)
        .foregroundStyle(ReceptorPalette.text)
        .brandTitle(AppTab.appName)
        .screenId(ScreenIds.sidebar)
    }
}
