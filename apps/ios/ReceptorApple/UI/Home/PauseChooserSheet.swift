import SwiftUI

struct PauseChooserSheet: View {
    @Environment(OwnerModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @Environment(\.rootLayout) private var layout
    @State private var agentId: String?
    @State private var message: String?
    @State private var contentPt: CGFloat?

    var body: some View {
        CardScreen {
            Text("Pause")
                .font(ReceptorType.sectionTitle)
                .frame(maxWidth: .infinity)
                .accessibilityAddTraits(.isHeader)
            Text("Stop new requests and decline any waiting for an answer.")
                .font(ReceptorType.body)
            Card {
                choiceRow(
                    title: "Everything",
                    detail: Plural.build(model.agents.count, "agent", "agents"),
                    isSelected: agentId == nil,
                    isPaused: false
                ) { agentId = nil }
                ForEach(model.agents) { agent in
                    Divider()
                    choiceRow(
                        title: agent.name,
                        detail: agent.access.pause.isPaused ? "Already paused" : agent.modeLabel,
                        isSelected: agentId == agent.id,
                        isPaused: agent.access.pause.isPaused
                    ) { agentId = agent.id }
                }
            }
            if let message {
                Card {
                    ProofErrorRow(message: message).cardRow()
                }
            }
        }
        .foregroundStyle(ReceptorPalette.text)
        .safeAreaInset(edge: .bottom, spacing: 0) {
            BottomActions {
                Button(confirmTitle, action: pause)
                    .buttonStyle(CapsuleButtonStyle(kind: .ink))
                    .accessibilityIdentifier(ScreenIds.pauseConfirm)
                Button("Cancel") { dismiss() }
                    .buttonStyle(QuietButtonStyle())
                    .accessibilityIdentifier(ScreenIds.pauseCancel)
            }
        }
        .onScrollGeometryChange(for: CGFloat.self) { geometry in
            geometry.contentSize.height + geometry.contentInsets.top + geometry.contentInsets.bottom
        } action: { _, heightPt in
            contentPt = heightPt
        }
        .presentationDetents(layout == .sidebar ? [.large] : [contentPt.map { .height($0) } ?? .medium])
        .sheetFitsContent()
        .screenId(ScreenIds.pauseChooser)
    }

    private var chosenAgent: AgentSummary? {
        agentId.flatMap(model.findAgent)
    }

    private var confirmTitle: String {
        chosenAgent.map { "Pause \($0.name)" } ?? "Pause everything"
    }

    private func choiceRow(
        title: String,
        detail: String,
        isSelected: Bool,
        isPaused: Bool,
        choose: @escaping () -> Void
    ) -> some View {
        Button(action: choose) {
            HStack {
                TwoLineText(title: title, detail: detail)
                Spacer()
                if isSelected {
                    Image(systemName: "checkmark")
                        .foregroundStyle(ReceptorPalette.text)
                }
            }
            .cardRow()
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(isPaused)
        .accessibilityAddTraits(isSelected ? .isSelected : [])
    }

    private func pause() {
        let agent = chosenAgent
        message = nil
        Task {
            let proof = if let agent {
                await model.pauseAgent(agent)
            } else {
                await model.pauseEverything()
            }
            guard proof == .proven else {
                message = ProofMessage.find(proof, biometry: model.biometry)
                return
            }
            dismiss()
        }
    }
}
