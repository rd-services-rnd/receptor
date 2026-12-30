import ReceptorCore
import SwiftUI

struct SignInAccessView: View {
    @Environment(OwnerModel.self) private var model
    @Environment(SharedFilesModel.self) private var sharedFiles
    let pending: PendingAuthorization
    let question: SetupQuestion?
    var ask: AddPhoneAsk?
    let onApproved: (SignInResult) -> Void
    let onDecline: () -> Void
    @State var abilities: Set<IosAbility>
    @State private var mode: ModeOption = .atSignIn
    @State private var itemIds: Set<String> = []
    @State private var message: String?
    @State private var isAsking = false

    var body: some View {
        List {
            if let replacing = ask?.replacing {
                Section {
                    VStack(alignment: .leading, spacing: Dimens.labelGap) {
                        Text(replacing.phone)
                            .font(ReceptorType.sectionTitle)
                        Text(replacing.line)
                            .font(ReceptorType.body)
                    }
                    .foregroundStyle(ReceptorPalette.text)
                    .bareRow()
                }
            }
            if let question {
                AskedAbilitySections(
                    question: question,
                    agentName: pending.facts.clientName,
                    isRefused: isRefused,
                    abilities: $abilities,
                    mode: $mode
                )
            } else if offered.isEmpty {
                ChangeAccessSection(line: "Nothing is shared yet.", mode: $mode)
            } else {
                everythingSections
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
        .navigationTitle(ask?.title ?? pending.facts.title)
        .listActionsAtStandardText { actions }
        .sheetAsTallAsContent(first: .large)
        .screenId(ScreenIds.signInAccess)
    }

    @ViewBuilder
    private var everythingSections: some View {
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
                        detail: abilities.contains(ability) ? nil : "Off for \(pending.facts.clientName)"
                    )
                }
                .accessibilityIdentifier(ScreenIds.abilityToggle(ability.key))
            }
        } header: {
            SectionTitle(
                title: "Shared abilities",
                link: offered.count > 1 ? .selectAll(offered, in: $abilities) : nil
            )
        } footer: {
            if let offLine {
                Text(offLine)
                    .font(ReceptorType.second)
                    .foregroundStyle(ReceptorPalette.text2)
            }
        }
    }

    @ViewBuilder
    private var actions: some View {
        ProofErrorAboveAction(message: message, identifier: ScreenIds.signInProofError)
        Button(action: connect) {
            if isRefused, let question {
                Text("\(verb) without \(question.ability.label)")
            } else {
                ProofLabel(verb: verb, biometry: model.biometry)
            }
        }
        .buttonStyle(CapsuleButtonStyle(kind: .ink))
        .disabled(isAsking)
        .accessibilityIdentifier(ScreenIds.signInConnect)
        Button(ask == nil ? "Don’t connect" : "Cancel", action: onDecline)
            .buttonStyle(CapsuleButtonStyle(kind: .outline))
            .accessibilityIdentifier(ScreenIds.signInDecline)
    }

    private var verb: String {
        ask?.verb ?? "Connect"
    }

    private var offered: [IosAbility] {
        question.map { [$0.ability] } ?? AbilityGroup.sort(model.state.usableDeviceAbilities)
    }

    private var isRefused: Bool {
        question.map { model.refusedByIos.contains($0.ability) } ?? false
    }

    private var chosen: Set<IosAbility> {
        isRefused ? [] : abilities.intersection(offered)
    }

    private var offLine: String? {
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
        let chosen = chosen
        let newAbility = chosen.subtracting(model.state.usableDeviceAbilities).first
        let chosenItemIds = chosen.contains(.files) ? itemIds : []
        Task {
            let proof = await model.approveSignIn(
                id: pending.id, mode: chosenMode.mode, abilities: chosen, turningOn: newAbility
            )
            isAsking = false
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
