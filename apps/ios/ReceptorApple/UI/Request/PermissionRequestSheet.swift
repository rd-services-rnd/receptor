import ReceptorCore
import SwiftUI

struct PermissionRequestSheet: View {
    @Environment(OwnerModel.self) private var model
    @Environment(PermissionRequestsModel.self) private var requests
    @Environment(\.dismiss) private var dismiss
    let requestId: String

    var body: some View {
        Group {
            if let request = requests.findRequest(requestId), let agent = model.findAgent(request.connectionId) {
                PermissionRequestView(request: request, agent: agent) { dismiss() }
            } else {
                EndedPage(
                    symbolName: "clock",
                    title: "This request has ended",
                    closeId: ScreenIds.permissionRequestEnded
                ) { dismiss() }
            }
        }
        .tint(ReceptorPalette.text)
        .presentationDetents([.large])
        .sheetFitsContent()
    }
}

struct PermissionRequestView: View {
    @Environment(OwnerModel.self) private var model
    @Environment(PermissionRequestsModel.self) private var requests
    let request: PermissionRequest
    let agent: AgentSummary
    let onAnswered: () -> Void
    @State private var turnedOn: Set<IosAbility> = []
    @State private var message: String?
    @State private var isAsking = false

    var body: some View {
        CardScreen {
            ScreenHeading(title: title).cardTextInset()
            if !offered.isEmpty {
                Card {
                    ForEach(offered, id: \.self) { ability in
                        if ability != offered.first {
                            Divider()
                        }
                        VStack(alignment: .leading, spacing: Dimens.labelGap) {
                            row(ability)
                            FullAccessNote(abilities: [ability], agentName: agent.name, isReadOnly: isReadOnly)
                        }
                        .cardRow()
                    }
                }
            }
            if !refused.isEmpty {
                AccessOffCard(words: .buildRefused(refused, others: offered))
            }
            AgentWordsSection(title: "\(agent.name) says", words: request.words)
            if !offered.isEmpty {
                Text("Only \(agent.name) gets this, and what it reads is sent to \(agent.name). You can turn it off at any time.")
                    .font(ReceptorType.second)
                    .foregroundStyle(ReceptorPalette.text2)
                    .cardTextInset()
            }
            if needsHealthConsent {
                HealthPoints()
                HealthCare(nextLine: HealthCopy.afterConsent)
            }
            if let message {
                Card {
                    ProofErrorRow(message: message).cardRow()
                }
            }
            PageActionsAtLargeText { actions }
        }
        .foregroundStyle(ReceptorPalette.text)
        .titledByHeading(title)
        .actionsAtStandardText { actions }
        .interactiveDismissDisabled(isAsking)
        .screenId(ScreenIds.permissionRequest)
    }

    private var only: IosAbility? {
        request.abilities.count == 1 ? request.abilities.first : nil
    }

    private var title: String {
        "\(agent.name) asks for access"
    }

    private var isReadOnly: Bool {
        ModeOption.find(agent.access.record.view) == .readOnly
    }

    private var refused: [IosAbility] {
        request.abilities.filter(model.refusedByIos.contains)
    }

    private var offered: [IosAbility] {
        request.abilities.filter { !model.refusedByIos.contains($0) }
    }

    private var chosen: [IosAbility] {
        only == nil ? offered.filter(turnedOn.contains) : offered
    }

    private var needsHealthConsent: Bool {
        chosen.contains(.health) && !model.state.usableDeviceAbilities.contains(.health)
    }

    @ViewBuilder
    private func row(_ ability: IosAbility) -> some View {
        let line = AbilityLine.build(ability, isOnPhone: true, record: agent.access.record, deviceNoun: DeviceWord.noun)
        if only == nil {
            ToggleRow(isOn: Binding(
                get: { turnedOn.contains(ability) },
                set: { isOn in
                    if isOn {
                        turnOn(ability)
                    } else {
                        turnedOn.remove(ability)
                    }
                }
            )) {
                IconRow(symbolName: ability.symbolName, title: ability.label, detail: line)
            }
            .disabled(isAsking)
            .accessibilityIdentifier(ScreenIds.abilityToggle(ability.key))
        } else {
            IconRow(symbolName: ability.symbolName, title: ability.label, detail: line)
        }
    }

    @ViewBuilder
    private var actions: some View {
        if !offered.isEmpty {
            Button(action: share) {
                if chosen.isEmpty {
                    Text("Turn on what you want first")
                } else {
                    ProofLabel(verb: shareVerb, biometry: model.biometry)
                }
            }
            .buttonStyle(CapsuleButtonStyle(kind: .ink))
            .disabled(isAsking || chosen.isEmpty)
            .accessibilityIdentifier(ScreenIds.permissionRequestShare)
        }
        Button("Not now", action: decline)
            .buttonStyle(QuietButtonStyle())
            .disabled(isAsking)
            .accessibilityIdentifier(ScreenIds.permissionRequestDecline)
    }

    private var shareVerb: String {
        if needsHealthConsent {
            return HealthCopy.accept
        }
        return only == nil ? "Share \(chosen.count)" : "Share"
    }

    private func turnOn(_ ability: IosAbility) {
        guard ability != .health else {
            turnedOn.insert(ability)
            return
        }
        run {
            if await model.askIos(ability) == .allowed {
                turnedOn.insert(ability)
            }
        }
    }

    private func share() {
        let accepted = chosen
        run {
            let proof = await requests.accept(request, abilities: accepted)
            guard proof == .proven else {
                message = proof == .refusedByIos ? nil : ProofMessage.find(proof, biometry: model.biometry)
                return
            }
            onAnswered()
        }
    }

    private func run(_ work: @escaping @MainActor () async -> Void) {
        message = nil
        isAsking = true
        Task {
            await work()
            isAsking = false
        }
    }

    private func decline() {
        requests.decline(request)
        onAnswered()
    }
}
