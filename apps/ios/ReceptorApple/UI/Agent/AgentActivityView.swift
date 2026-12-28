import SwiftUI

struct AgentActivityView: View {
    @Environment(OwnerModel.self) private var model
    let agentId: String

    var body: some View {
        let entries = model.activity.filter { $0.actor == agentId }
        let name = model.findAgent(agentId)?.name ?? ActivityLine.goneAgentName
        List {
            if entries.isEmpty {
                Text("Nothing from \(name) yet.")
                    .font(ReceptorType.body)
                    .foregroundStyle(ReceptorPalette.text2)
            }
            ActivityFeed(entries: entries, isFromOneAgent: true)
        }
        .receptorList()
        .navigationTitle("Activity from \(name)")
        .toolbarTitleDisplayMode(.inline)
        .screenId(ScreenIds.agentActivityScreen)
    }
}
