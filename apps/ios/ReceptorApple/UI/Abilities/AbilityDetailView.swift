import ReceptorCore
import SwiftUI

struct AbilityDetailView: View {
    @Environment(OwnerModel.self) private var model
    @Environment(OwnerProblems.self) private var problems
    let ability: IosAbility
    @State private var message: String?
    @State private var shareAsk: ShareAsk?
    @State private var sharedItemsPage: SharedItemsPage?

    var body: some View {
        let isOnPhone = model.state.usableDeviceAbilities.contains(ability)
        let isAccessOff = model.refusedByIos.contains(ability) || (isOnPhone && problems.facts.accessOff.contains(ability))
        List {
            if isAccessOff {
                Section { AccessOffCard(words: .buildAccessOff([ability])).bareRow() }
            }
            Section {
                ToggleRow(isOn: Binding(get: { isOnPhone }, set: { changeDevice(isOn: $0) })) {
                    IconRow(symbolName: ability.symbolName, title: "Share on this \(DeviceWord.noun)")
                }
                .disabled(!model.isOnDevice(ability))
                .accessibilityIdentifier(ScreenIds.abilityDeviceSwitch)
            } footer: {
                AbilityFooter(text: buildDeviceFooter(isOnPhone: isOnPhone), ability: ability, isOnPhone: isOnPhone)
            }
            Section {
                if model.agents.isEmpty {
                    Text(EmptyText.noAgents)
                        .font(ReceptorType.body)
                        .foregroundStyle(ReceptorPalette.text2)
                }
                ForEach(model.agents) { agent in
                    agentToggle(agent, isOnPhone: isOnPhone)
                }
            } header: {
                SectionTitle(title: "Agents")
            } footer: {
                if let footer = ability.agentsFooter {
                    Text(footer)
                        .font(ReceptorType.second)
                        .foregroundStyle(ReceptorPalette.text2)
                }
                if ability == .health, isOnPhone {
                    VStack(alignment: .leading, spacing: Dimens.labelGap) {
                        Text(HealthCopy.agentsFooter)
                        Text(HealthCopy.typesFooter)
                    }
                    .font(ReceptorType.second)
                    .foregroundStyle(ReceptorPalette.text2)
                }
            }
            if ability == .photos {
                PhotoSearchSection(isPhotosOnPhone: isOnPhone)
            }
            if ability == .files, isOnPhone {
                SharedItemsSection { sharedItemsPage = $0 }
            }
            if let message {
                Section {
                    ProofErrorRow(message: message)
                }
            }
        }
        .receptorList(startsWith: isAccessOff ? .bareRow : .card)
        .navigationTitle(ability.label)
        .toolbarTitleDisplayMode(.inline)
        .screenId(ScreenIds.abilityDetail)
        .shareSheet($shareAsk)
        .sheet(item: $sharedItemsPage) { page in
            SharedItemsSheet(page: page) { sharedItemsPage = $0 }
        }
        .onHomeOpening {
            sharedItemsPage = nil
        }
    }

    private func buildDeviceFooter(isOnPhone: Bool) -> String {
        guard ability == .health else {
            return isOnPhone ? "Turning this off stops every agent using it." : "Turn this on to choose which agents can use it."
        }
        guard model.isOnDevice(ability) else {
            return HealthCopy.unavailable
        }
        return isOnPhone ? HealthCopy.offFooter : HealthCopy.onFooter
    }

    private func agentToggle(_ agent: AgentSummary, isOnPhone: Bool) -> some View {
        let isOn = isOnPhone && agent.access.abilities.contains(ability)
        return ToggleRow(isOn: Binding(
            get: { isOn },
            set: { isOnPhone ? changeAgent(agent, isOn: $0) : startSharing(with: agent) }
        )) {
            TwoLineText(title: agent.name, detail: AbilityLine.build(
                ability,
                isOnPhone: isOnPhone,
                record: agent.access.record,
                deviceNoun: DeviceWord.noun
            ))
        }
        .disabled(!model.isOnDevice(ability))
        .accessibilityIdentifier(ScreenIds.abilityAgentSwitch(agent.id))
    }

    private func changeDevice(isOn: Bool) {
        message = nil
        guard !isOn else {
            startSharing()
            return
        }
        Task {
            let proof = await model.stopSharing(ability)
            message = ProofMessage.find(proof, biometry: model.biometry)
        }
    }

    private func startSharing(with agent: AgentSummary? = nil) {
        message = nil
        Task {
            guard await model.canStartSharing(ability) else { return }
            shareAsk = ShareAsk(ability: ability, startingAgentId: agent?.id)
        }
    }

    private func changeAgent(_ agent: AgentSummary, isOn: Bool) {
        message = nil
        Task {
            let proof = await model.setAgentAbility(ability, isOn: isOn, agent: agent)
            message = ProofMessage.find(proof, biometry: model.biometry)
        }
    }
}
