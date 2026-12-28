import ReceptorCore
import SwiftUI

struct SharedItemView: View {
    @Environment(OwnerModel.self) private var model
    @Environment(SharedFilesModel.self) private var sharedFiles
    @Environment(\.dismiss) private var dismiss
    let itemId: String
    @State private var message: String?

    var body: some View {
        if let item = sharedFiles.findItem(itemId) {
            content(item)
        } else {
            NoticePage(symbolName: "folder.badge.minus", title: "This was removed")
        }
    }

    private func content(_ item: SharedItem) -> some View {
        List {
            Section {
                if model.agents.isEmpty {
                    Text(EmptyText.noAgents)
                        .font(ReceptorType.body)
                        .foregroundStyle(ReceptorPalette.text2)
                }
                ForEach(model.agents) { agent in
                    agentToggle(agent, item: item)
                }
            } header: {
                SectionTitle(title: "Agents")
            } footer: {
                if item.isFolder {
                    Text(ShareFolderText.agentsCanRead)
                        .font(ReceptorType.second)
                        .foregroundStyle(ReceptorPalette.text2)
                }
            }
            if let message {
                Section {
                    ProofErrorRow(message: message)
                }
            }
            ListActionsAtLargeText { actions(item) }
        }
        .receptorList()
        .navigationTitle(item.name)
        .toolbarTitleDisplayMode(.inline)
        .listActionsAtStandardText { actions(item) }
        .screenId(ScreenIds.sharedItem)
    }

    @ViewBuilder
    private func actions(_ item: SharedItem) -> some View {
        Button("Done") { dismiss() }
            .buttonStyle(CapsuleButtonStyle(kind: .ink))
        Button("Stop sharing") { remove(item) }
            .buttonStyle(CapsuleButtonStyle(kind: .destructive))
            .accessibilityIdentifier(ScreenIds.sharedItemRemove)
    }

    private func agentToggle(_ agent: AgentSummary, item: SharedItem) -> some View {
        let isOn = item.isShared(with: agent.id)
        let hasFiles = model.state.usableDeviceAbilities.contains(.files) && agent.access.abilities.contains(.files)
        return ToggleRow(isOn: Binding(get: { isOn }, set: { change(item, agent: agent, isShared: $0) })) {
            TwoLineText(title: agent.name, detail: hasFiles ? agent.modeLabel : "Files is off for \(agent.name)")
        }
    }

    private func change(_ item: SharedItem, agent: AgentSummary, isShared: Bool) {
        message = nil
        Task {
            let proof = await sharedFiles.setShared(item, with: agent, isShared: isShared)
            message = ProofMessage.find(proof, biometry: model.biometry)
        }
    }

    private func remove(_ item: SharedItem) {
        let proof = sharedFiles.remove(item)
        guard proof == .proven else {
            message = ProofMessage.find(proof, biometry: model.biometry)
            return
        }
        dismiss()
    }
}
