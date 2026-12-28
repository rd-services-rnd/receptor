import ReceptorCore
import SwiftUI

struct SignInAccessView: View {
    @Environment(OwnerModel.self) private var model
    @Environment(SharedFilesModel.self) private var sharedFiles
    let pending: PendingAuthorization
    let onApproved: (SignInResult) -> Void
    let onDecline: () -> Void
    @State private var mode: ModeOption = .atSignIn
    @State private var abilities: Set<IosAbility> = []
    @State private var itemIds: Set<String> = []
    @State private var message: String?
    @State private var isAsking = false

    var body: some View {
        List {
            Section {
                ModeChoiceRows(selected: mode) { mode = $0 }
            } header: {
                SectionTitle(title: "Choose a mode")
            }
            Section {
                ForEach(sharedOnPhone, id: \.self) { ability in
                    ToggleRow(isOn: .member(ability, of: $abilities)) {
                        IconRow(
                            symbolName: ability.symbolName,
                            title: ability.label,
                            detail: abilities.contains(ability) ? nil : "Off for \(pending.facts.clientName)"
                        )
                    }
                    .accessibilityIdentifier(ScreenIds.abilityToggle(ability.key))
                }
            } header: {
                SectionTitle(
                    title: "Shared abilities",
                    link: sharedOnPhone.isEmpty ? nil : .selectAll(sharedOnPhone, in: $abilities)
                )
            } footer: {
                if let offLine {
                    Text(offLine)
                        .font(ReceptorType.second)
                        .foregroundStyle(ReceptorPalette.text2)
                }
            }
            if abilities.contains(.files), !sharedFiles.items.isEmpty {
                Section {
                    ForEach(sharedFiles.items) { item in
                        ToggleRow(isOn: .member(item.id, of: $itemIds)) {
                            IconRow(
                                symbolName: item.symbolName,
                                title: item.name,
                                detail: itemIds.contains(item.id) ? nil : "Off for \(pending.facts.clientName)"
                            )
                        }
                        .accessibilityIdentifier(ScreenIds.sharedItemRow(item.id))
                    }
                } header: {
                    SectionTitle(title: "Folders and files")
                }
            }
            if let message {
                Section {
                    ProofErrorRow(message: message)
                }
            }
            ListActionsAtLargeText { actions }
        }
        .receptorList()
        .navigationTitle(pending.facts.title)
        .listActionsAtStandardText { actions }
        .screenId(ScreenIds.signInAccess)
    }

    @ViewBuilder
    private var actions: some View {
        Button(action: connect) {
            ProofLabel(verb: "Connect", biometry: model.biometry)
        }
        .buttonStyle(CapsuleButtonStyle(kind: .ink))
        .disabled(isAsking)
        .accessibilityIdentifier(ScreenIds.signInConnect)
        Button("Don’t connect", action: onDecline)
            .buttonStyle(CapsuleButtonStyle(kind: .outline))
            .accessibilityIdentifier(ScreenIds.signInDecline)
    }

    private var sharedOnPhone: [IosAbility] {
        AbilityGroup.sort(model.state.usableDeviceAbilities)
    }

    private var offLine: String? {
        let off = AbilityGroup.listMissing(from: model.state.usableDeviceAbilities).map(\.label)
        guard !sharedOnPhone.isEmpty else {
            return "Nothing is shared on this \(DeviceWord.noun) yet."
        }
        guard !off.isEmpty else {
            return nil
        }
        return "Off on this \(DeviceWord.noun): \(NameList.build(off))."
    }

    private func connect() {
        message = nil
        isAsking = true
        let chosenMode = mode
        let chosen = abilities.intersection(model.state.usableDeviceAbilities)
        let chosenItemIds = chosen.contains(.files) ? itemIds : []
        Task {
            let proof = await model.approveSignIn(id: pending.id, mode: chosenMode.mode, abilities: chosen)
            isAsking = false
            guard proof == .proven else {
                message = ProofMessage.find(proof, biometry: model.biometry)
                return
            }
            saveItems(chosenItemIds)
            onApproved(SignInResult(name: pending.facts.clientName, mode: chosenMode, abilities: AbilityGroup.sort(chosen)))
        }
    }

    private func saveItems(_ chosenItemIds: Set<String>) {
        guard let approved = model.approvedSignIn, approved.pendingId == pending.id else {
            return
        }
        sharedFiles.chooseAtSignIn(
            itemIds: chosenItemIds,
            connectionId: approved.connectionId,
            agentName: pending.clientName
        )
    }
}
