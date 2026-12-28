import SwiftUI

struct ModePickerView: View {
    @Environment(OwnerModel.self) private var model
    let agentId: String
    @State private var message: String?

    var body: some View {
        if let agent = model.findAgent(agentId) {
            content(agent)
        } else {
            AgentGoneView()
        }
    }

    private func content(_ agent: AgentSummary) -> some View {
        let current = ModeOption.find(agent.access.record.view)
        return List {
            Section {
                Text("Giving \(agent.name) more access needs \(model.biometry?.name ?? "your approval").")
                    .font(ReceptorType.body)
                    .foregroundStyle(ReceptorPalette.text)
                    .bareRow()
            }
            Section {
                if current == nil {
                    LabeledContent("Now", value: agent.modeLabel)
                }
                ModeChoiceRows(selected: current, canAskToChange: agent.access.canAskToChange) { choose($0, agent: agent) }
            } header: {
                SectionTitle(title: "Choose a mode")
            }
            if let message {
                Section {
                    ProofErrorRow(message: message)
                }
            }
        }
        .receptorList(startsWith: .bareRow)
        .navigationTitle("Mode for \(agent.name)")
        .toolbarTitleDisplayMode(.inline)
        .screenId(ScreenIds.modePicker)
    }

    private func choose(_ option: ModeOption, agent: AgentSummary) {
        message = nil
        Task {
            let proof = await model.setMode(option.mode, agent: agent)
            message = ProofMessage.find(proof, biometry: model.biometry)
        }
    }
}

struct AgentGoneView: View {
    var body: some View {
        ContentUnavailableView(
            "This agent isn’t connected",
            systemImage: "nosign"
        )
        .background(ReceptorPalette.bg)
    }
}
