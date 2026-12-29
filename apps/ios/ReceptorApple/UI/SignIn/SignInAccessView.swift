import ReceptorCore
import SwiftUI

struct SignInAccessView: View {
    @Environment(OwnerModel.self) private var model
    @Environment(SharedFilesModel.self) private var sharedFiles
    let pending: PendingAuthorization
    let asked: IosAbility?
    let onApproved: (SignInResult) -> Void
    let onDecline: () -> Void
    @State var abilities: Set<IosAbility>
    @State private var mode: ModeOption = .atSignIn
    @State private var itemIds: Set<String> = []
    @State private var message: String?
    @State private var isAsking = false

    var body: some View {
        List {
            if let asked, model.refusedByIos.contains(asked) {
                Section { AccessOffCard(abilities: [asked]).bareRow() }
            }
            Section {
                ModeChoiceRows(selected: mode) { mode = $0 }
            } header: {
                SectionTitle(title: "Choose a mode")
            }
            Section {
                ForEach(offered, id: \.self) { ability in
                    ToggleRow(isOn: .member(ability, of: $abilities)) {
                        IconRow(
                            symbolName: ability.symbolName,
                            title: ability.label,
                            detail: describe(ability)
                        )
                    }
                    .accessibilityIdentifier(ScreenIds.abilityToggle(ability.key))
                }
            } header: {
                SectionTitle(
                    title: "Shared abilities",
                    link: offered.isEmpty ? nil : .selectAll(offered, in: $abilities)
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
            ListActionsAtLargeText { actions }
        }
        .receptorList()
        .navigationTitle(pending.facts.title)
        .listActionsAtStandardText { actions }
        .screenId(ScreenIds.signInAccess)
    }

    @ViewBuilder
    private var actions: some View {
        ProofErrorAboveAction(message: message, identifier: ScreenIds.signInProofError)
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

    private var offered: [IosAbility] {
        AbilityGroup.sort(model.state.usableDeviceAbilities.union([asked].compactMap(\.self)))
    }

    private var newAbility: IosAbility? {
        asked.flatMap { abilities.contains($0) && !model.state.usableDeviceAbilities.contains($0) ? $0 : nil }
    }

    private func describe(_ ability: IosAbility) -> String? {
        guard abilities.contains(ability) else {
            return "Off for \(pending.facts.clientName)"
        }
        return ability == newAbility ? "Connecting turns this on for this \(DeviceWord.noun)." : nil
    }

    private var offLine: String? {
        guard !offered.isEmpty else {
            return "Nothing is shared on this \(DeviceWord.noun) yet."
        }
        let off = AbilityGroup.listMissing(from: Set(offered)).map(\.label)
        guard !off.isEmpty else {
            return nil
        }
        return "Off on this \(DeviceWord.noun): \(NameList.build(off))."
    }

    private func connect() {
        message = nil
        isAsking = true
        let chosenMode = mode
        let newAbility = newAbility
        let chosen = abilities.intersection(offered)
        let chosenItemIds = chosen.contains(.files) ? itemIds : []
        Task {
            let proof = await model.approveSignIn(
                id: pending.id, mode: chosenMode.mode, abilities: chosen, turningOn: newAbility
            )
            isAsking = false
            if proof == .refusedByIos, let newAbility {
                abilities.remove(newAbility)
            }
            guard proof == .proven else {
                message = ProofMessage.find(proof, biometry: model.biometry)
                return
            }
            saveItems(chosenItemIds)
            onApproved(SignInResult(
                name: pending.facts.clientName,
                app: .find(clientName: pending.clientName),
                mode: chosenMode,
                abilities: AbilityGroup.sort(chosen),
                question: model.approvedSignIn?.question
            ))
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
