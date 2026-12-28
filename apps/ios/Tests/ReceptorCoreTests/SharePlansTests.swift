import ReceptorProtocol
import Testing
@testable import ReceptorCore

@Suite struct SharePlansTests {
    private static let state = OwnerState(
        hasFinishedWelcome: true,
        pause: .on,
        deviceAbilities: [.contacts],
        agents: [
            "one": AgentAccess(record: .build(.careful), abilities: [.contacts]),
            "two": AgentAccess(record: .build(.readOnly), abilities: [.camera]),
            "three": AgentAccess(record: .build(.careful), abilities: []),
        ]
    )

    private static func buildShare(_ id: String, _ isOn: Bool) -> AgentShare {
        AgentShare(connectionId: id, name: id.capitalized, isOn: isOn)
    }

    @Test func onePlanHoldsThePhoneAndEveryAgentWithANoteForEachChange() {
        let shares = [Self.buildShare("one", true), Self.buildShare("two", false), Self.buildShare("three", false)]
        let change = Self.state.planShare(.camera, with: shares)

        #expect(change.before == Self.state)
        #expect(change.needsBiometric)
        #expect(change.after.deviceAbilities == [.contacts, .camera])
        #expect(change.after.findAgent("one")?.abilities == [.contacts, .camera])
        #expect(change.after.findAgent("two")?.abilities == [])
        #expect(change.after.findAgent("three") == Self.state.findAgent("three"))
        #expect(change.notes == [
            OwnerAuditNote(action: .abilityOn, detail: "This phone: Camera"),
            OwnerAuditNote(action: .abilityOn, detail: "One: Camera"),
            OwnerAuditNote(action: .abilityOff, detail: "Two: Camera"),
        ])
    }

    @Test func anAgentThatKeepsItsSavedChoiceHasNoNote() {
        let change = Self.state.planShare(.camera, with: [Self.buildShare("two", true)])

        #expect(change.after.agents == Self.state.agents)
        #expect(change.notes == [OwnerAuditNote(action: .abilityOn, detail: "This phone: Camera")])
    }

    @Test func sharingWithNoAgentTurnsOnOnlyThePhone() {
        let change = Self.state.planShare(.camera, with: [])

        #expect(change.after.deviceAbilities == [.contacts, .camera])
        #expect(change.after.agents == Self.state.agents)
        #expect(change.needsBiometric)
    }

    @Test func anAgentThatWasDisconnectedIsLeftOut() {
        let change = Self.state.planShare(.camera, with: [Self.buildShare("gone", true), Self.buildShare("one", true)])

        #expect(change.after.findAgent("gone") == nil)
        #expect(change.after.agents.count == Self.state.agents.count)
        #expect(change.notes.map(\.detail) == ["This phone: Camera", "One: Camera"])
    }

    @Test func appleHealthIsSharedOnlyThroughItsConsent() {
        let shares = [Self.buildShare("one", true), Self.buildShare("gone", true)]
        #expect(!Self.state.planShare(.health, with: shares).isChange)

        let change = Self.state.planHealthConsent(atMs: 5, shares: shares)
        #expect(change.needsBiometric)
        #expect(change.after.canUseHealth(connectionId: "one"))
        #expect(!change.after.canUseHealth(connectionId: "two"))
        #expect(change.after.findAgent("gone") == nil)
        #expect(change.notes.map(\.detail) == ["This phone: Apple Health", "One: Apple Health"])
    }
}
