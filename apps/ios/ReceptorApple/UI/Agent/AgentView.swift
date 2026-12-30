import ReceptorCore
import SwiftUI

struct AgentView: View {
    @Environment(OwnerModel.self) private var model
    @Environment(OwnerProblems.self) private var problems
    @Environment(SharedFilesModel.self) private var sharedFiles
    @Environment(\.dismiss) private var dismiss
    @Environment(\.rootLayout) private var layout
    @Environment(\.dynamicTypeSize) private var textSize
    let agentId: String
    let open: (HomeRoute) -> Void
    @State private var message: String?
    @State private var isDisconnectAsked = false
    @State private var shareAsk: ShareAsk?

    var body: some View {
        if let agent = model.findAgent(agentId) {
            content(agent)
        } else {
            AgentGoneView()
        }
    }

    private func content(_ agent: AgentSummary) -> some View {
        let onPhone = AbilityGroup.sort(model.state.usableDeviceAbilities)
        let shared = onPhone.filter(agent.access.abilities.contains)
        let notShared = onPhone.filter { !agent.access.abilities.contains($0) }
        let offPhone = AbilityGroup.listMissing(from: model.state.usableDeviceAbilities)
        let refused = offPhone.filter(model.refusedByIos.contains)
        return List {
            Section {
                VStack(alignment: .leading, spacing: Dimens.unit) {
                    if layout == .sidebar {
                        Text(agent.name)
                            .font(ReceptorType.screenTitle)
                            .foregroundStyle(ReceptorPalette.text)
                            .accessibilityAddTraits(.isHeader)
                    }
                    Text(buildStatus(agent))
                        .font(ReceptorType.second)
                        .foregroundStyle(ReceptorPalette.text2)
                }
                .bareRow(isAfterBareRow: layout != .sidebar)
            }
            if agent.signIn == .signedOut {
                Section { SignedOutBanner(agent: agent) { open(.reconnect(agent.id)) }.bareRow(isAfterBareRow: true) }
            }
            Section {
                NavigationLink(value: HomeRoute.mode(agent.id)) {
                    let option = ModeOption.find(agent.access.record.view)
                    IconRow(
                        symbolName: option?.symbolName ?? AppTab.abilities.symbolName,
                        title: agent.modeLabel,
                        detail: option?.buildLine(canAskToChange: agent.access.canAskToChange)
                    )
                }
                .accessibilityIdentifier(ScreenIds.agentMode)
                changesToggle(agent)
            } header: {
                SectionTitle(title: "Mode")
            }
            Section {
                if shared.isEmpty {
                    Text("Nothing shared with \(agent.name) yet.")
                        .font(ReceptorType.body)
                        .foregroundStyle(ReceptorPalette.text2)
                }
                ForEach(shared, id: \.self) { ability in
                    abilityToggle(ability, agent: agent)
                    if ability == .files, sharedFiles.listItems(connectionId: agent.id).isEmpty {
                        noFoldersLink
                    }
                }
            } header: {
                SectionTitle(title: "Shared with \(agent.name)")
            }
            if !notShared.isEmpty {
                Section {
                    ForEach(notShared, id: \.self) { abilityToggle($0, agent: agent) }
                } header: {
                    SectionTitle(title: "More")
                }
            }
            if !refused.isEmpty {
                Section { AccessOffCard(words: .buildAccessOff(refused)).bareRow() }
            }
            if !offPhone.isEmpty {
                Section {
                    ForEach(offPhone, id: \.self) { startToggle($0, agent: agent) }
                } header: {
                    SectionTitle(title: ShareText.offOnDevice)
                }
            }
            Section {
                NavigationLink(value: HomeRoute.agentActivity(agent.id)) {
                    IconRow(symbolName: "clock", title: "Activity from \(agent.name)")
                }
                .accessibilityIdentifier(ScreenIds.agentActivity)
            }
            if let message {
                Section {
                    ProofErrorRow(message: message)
                }
            }
            ListActionsAtLargeText { actions(agent) }
        }
        .receptorList(startsWith: .bareRow)
        .navigationTitle(agent.name)
        .navigationBarTitleDisplayMode(layout == .sidebar ? .inline : .large)
        .listActionsAtStandardText { actions(agent) }
        .shareSheet($shareAsk)
        .onHomeOpening { isDisconnectAsked = false }
        .screenId(ScreenIds.agent)
    }

    private func actions(_ agent: AgentSummary) -> some View {
        ViewThatFits(in: .horizontal) {
            EqualWidthRow(spacingPt: Dimens.itemGap) { stopButtons(agent) }
            VStack(spacing: Dimens.labelGap) { stopButtons(agent) }
        }
    }

    @ViewBuilder
    private func stopButtons(_ agent: AgentSummary) -> some View {
        if agent.access.pause.isPaused {
            Button("Resume") { resume(agent) }
                .buttonStyle(CapsuleButtonStyle(kind: .tonal))
                .accessibilityIdentifier(ScreenIds.agentResume)
        } else {
            Button("Pause") { pause(agent) }
                .buttonStyle(CapsuleButtonStyle(kind: .tonal))
                .accessibilityIdentifier(ScreenIds.agentPause)
        }
        Button("Disconnect") { isDisconnectAsked = true }
            .buttonStyle(CapsuleButtonStyle(kind: .destructive))
            .accessibilityIdentifier(ScreenIds.agentDisconnect)
            .confirmationDialog("Disconnect \(agent.name)?", isPresented: $isDisconnectAsked, titleVisibility: .visible) {
                Button("Disconnect \(agent.name)", role: .destructive) { disconnect(agent) }
            } message: {
                Text("\(agent.name) loses access to this \(DeviceWord.noun), and its mode and shared abilities here are removed.")
            }
    }

    private func abilityToggle(_ ability: IosAbility, agent: AgentSummary) -> some View {
        let isOn = agent.access.abilities.contains(ability)
        return ToggleRow(isOn: Binding(get: { isOn }, set: { change(ability, isOn: $0, agent: agent) })) {
            IconRow(symbolName: ability.symbolName, title: ability.label, detail: isOn && problems.facts.accessOff.contains(ability) ? ProblemWords.accessOff : AbilityLine.find(
                ability,
                isOnForAgent: isOn,
                record: agent.access.record,
                agentName: agent.name
            ))
        }
        .accessibilityIdentifier(ScreenIds.abilityToggle(ability.key))
    }

    private var noFoldersLink: some View {
        NavigationLink(value: HomeRoute.ability(.files)) {
            Text(ShareFolderText.nothingShared)
                .font(ReceptorType.second)
                .foregroundStyle(ReceptorPalette.text2)
                .padding(.leading, textSize.isAccessibilitySize ? 0 : Dimens.icon + Dimens.itemGap)
        }
        .listRowSeparator(.hidden, edges: .top)
        .accessibilityIdentifier(ScreenIds.agentNoFolders)
    }

    private func startToggle(_ ability: IosAbility, agent: AgentSummary) -> some View {
        ToggleRow(isOn: Binding(get: { false }, set: { _ in startSharing(ability, with: agent) })) {
            IconRow(symbolName: ability.symbolName, title: ability.label)
        }
        .disabled(!model.isOnDevice(ability))
        .accessibilityIdentifier(ScreenIds.abilityToggle(ability.key))
    }

    private func changesToggle(_ agent: AgentSummary) -> some View {
        let canChange = agent.access.record.settings.canAct
        return ToggleRow(isOn: Binding(
            get: { agent.access.canAskToChange },
            set: { changeAsking(isOn: $0, agent: agent) }
        )) {
            IconRow(
                symbolName: ActivitySymbol.changes,
                title: "Can ask to make changes",
                detail: canChange ? "Contacts, Calendar, Reminders and Apple Health" : "Read only can’t make changes"
            )
        }
        .accessibilityIdentifier(ScreenIds.agentChanges)
    }

    private func buildStatus(_ agent: AgentSummary) -> String {
        if agent.signIn == .signedOut {
            return "\(agent.clientHost) · connected \(TimeText.buildDay(agent.connectedAtMs)) · signed out"
        }
        let connected = "Connected \(TimeText.buildDay(agent.connectedAtMs))"
        if agent.access.pause.isPaused {
            return "\(connected) · Paused"
        }
        return "\(connected) · \(agent.lastUsedAtMs == nil ? "Not used yet" : agent.buildLatest(nowMs: TimeText.nowMs()))"
    }

    private func change(_ ability: IosAbility, isOn: Bool, agent: AgentSummary) {
        message = nil
        Task {
            let proof = await model.setAgentAbility(ability, isOn: isOn, agent: agent)
            message = ProofMessage.find(proof, biometry: model.biometry)
        }
    }

    private func startSharing(_ ability: IosAbility, with agent: AgentSummary) {
        message = nil
        Task {
            guard await model.canStartSharing(ability) else { return }
            shareAsk = ShareAsk(ability: ability, startingAgentId: agent.id)
        }
    }

    private func changeAsking(isOn: Bool, agent: AgentSummary) {
        message = nil
        Task {
            let proof = await model.setAgentChanges(isOn, agent: agent)
            message = ProofMessage.find(proof, biometry: model.biometry)
        }
    }

    private func pause(_ agent: AgentSummary) {
        message = nil
        Task {
            let proof = await model.pauseAgent(agent)
            message = ProofMessage.find(proof, biometry: model.biometry)
        }
    }

    private func resume(_ agent: AgentSummary) {
        message = nil
        Task {
            let proof = await model.resumeAgent(agent)
            message = ProofMessage.find(proof, biometry: model.biometry)
        }
    }

    private func disconnect(_ agent: AgentSummary) {
        Task {
            await model.disconnect(agent)
            dismiss()
        }
    }
}
