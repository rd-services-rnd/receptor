import Foundation
import ReceptorProtocol
import Testing
@testable import ReceptorCore

@Suite("Health consent") struct HealthConsentTests {
    private static let healthCommands = IosCommand.allCases.filter { $0.ability == .health }

    private func buildState(mode: AgentMode = .fullAccess, consent: HealthConsent?, device: Set<IosAbility> = [.health]) -> OwnerState {
        let agent = AgentAccess(record: .build(mode), abilities: [.health, .contacts], canAskToChange: true)
        return OwnerState(
            hasFinishedWelcome: true, pause: .on, deviceAbilities: device, agents: ["one": agent, "two": agent], healthConsent: consent
        )
    }

    private func decide(_ state: OwnerState, _ command: IosCommand) throws -> IosGateDecision {
        let call = try IosCommandCall.parse(argv: command.words + command.arguments.map { _ in "weight" })
        return state.decide(call: call, connectionId: "one")
    }

    @Test("Every health command is refused without a current consent", arguments: healthCommands)
    func gated(command: IosCommand) throws {
        let refusal = IosGateDecision.refuse(.deviceAbilityOff(.health))
        #expect(try decide(buildState(consent: nil), command) == refusal)
        #expect(try decide(buildState(consent: HealthConsent(version: 0, atMs: 1)), command) == refusal)
        #expect(try decide(buildState(consent: HealthConsent(atMs: 1)), command) != refusal)
    }

    @Test("Adding and deleting ask in every mode that can act, Full access included", arguments: AgentMode.allCases)
    func alwaysAsks(mode: AgentMode) throws {
        let state = buildState(mode: mode, consent: HealthConsent(atMs: 1))
        let expected: IosGateDecision = switch mode {
        case .readOnly: .refuse(.readOnly)
        case .askMeFirst: .ask(.everyStep)
        default: .ask(.outbound)
        }
        #expect(try decide(state, .healthWrite) == expected)
        #expect(try decide(state, .healthDelete) == expected)
    }

    @Test("Agreeing turns Health on for the phone and for no agent")
    func agree() {
        let state = OwnerState(hasFinishedWelcome: true, pause: .on, deviceAbilities: [.contacts], agents: [
            "one": AgentAccess(record: .build(.careful), abilities: [.contacts]),
        ])
        let change = state.planHealthConsent(atMs: 5, shares: [])
        #expect(change.needsBiometric)
        #expect(change.after.deviceAbilities == [.contacts, .health])
        #expect(change.after.healthConsent == HealthConsent(atMs: 5))
        #expect(change.after.agents == state.agents)
        #expect(!change.after.canUseHealth(connectionId: "one"))
        #expect(change.notes == [OwnerAuditNote(action: .abilityOn, detail: "This phone: Apple Health")])
    }

    @Test("An agreement made before the current list of types asks again, before anything is shared", arguments: [1, 2])
    func earlierVersionAsksAgain(version: Int) throws {
        #expect(HealthConsent.currentVersion == 3)
        let state = buildState(consent: HealthConsent(version: version, atMs: 1))
        #expect(!state.hasHealthConsent)
        #expect(!state.usableDeviceAbilities.contains(.health))
        for command in Self.healthCommands {
            #expect(try decide(state, command) == .refuse(.deviceAbilityOff(.health)))
        }
        let change = state.planHealthConsent(atMs: 5, shares: [])
        #expect(change.needsBiometric)
        #expect(change.after.healthConsent == HealthConsent(version: 3, atMs: 5))
        #expect(change.after.agents == state.agents)
    }

    @Test("The plain switch can't turn Health on without consent")
    func plainSwitch() {
        #expect(!OwnerState.initial.planShare(.health, with: []).isChange)
    }

    @Test("Turning Health off withdraws the consent and removes it from every agent")
    func withdraw() {
        let change = buildState(consent: HealthConsent(atMs: 5), device: [.health, .contacts]).planStopSharing(.health)
        #expect(!change.needsBiometric)
        #expect(change.after.healthConsent == nil)
        #expect(change.after.deviceAbilities == [.contacts])
        #expect(change.after.agents.values.allSatisfy { $0.abilities == [.contacts] })
        #expect(!change.after.planStopSharing(.health).isChange)
    }

    @Test("Finishing the welcome never turns Health on without an agreement")
    func welcome() {
        let change = OwnerState.initial.planFinishWelcome(abilities: Set(IosAbility.allCases))
        #expect(!change.after.deviceAbilities.contains(.health))
        #expect(!change.notes.contains { $0.detail.contains("Apple Health") })
        #expect(change.after.healthConsent == nil)
        #expect(!OwnerState.initial.planFinishWelcome(abilities: [.health]).needsBiometric)
    }

    @Test("Finishing the welcome saves the agreement and every ability in one change")
    func welcomeWithAgreement() {
        let consent = HealthConsent(atMs: 5)
        let change = OwnerState.initial.planFinishWelcome(abilities: [.contacts], healthConsent: consent)
        #expect(change.needsBiometric)
        #expect(change.after.hasFinishedWelcome)
        #expect(change.after.healthConsent == consent)
        #expect(change.after.usableDeviceAbilities == [.contacts, .health])
        #expect(change.notes.map(\.detail) == ["This phone: Contacts", "This phone: Apple Health"])
        #expect(OwnerState.initial.planFinishWelcome(abilities: [], healthConsent: consent).needsBiometric)
    }

    @Test("Other changes keep the consent")
    func kept() throws {
        let state = buildState(consent: HealthConsent(atMs: 5))
        #expect(state.planPauseEverything(atMs: 9).after.healthConsent == HealthConsent(atMs: 5))
        #expect(try OwnerFile.parse(OwnerFile.build(state)) == state)
    }
}
