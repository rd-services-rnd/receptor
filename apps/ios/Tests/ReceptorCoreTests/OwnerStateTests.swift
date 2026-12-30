import Foundation
import ReceptorProtocol
import Testing
@testable import ReceptorCore

struct OwnerStateTests {
    private let agentId = "c1"

    private func stateWithAgent(mode: AgentMode = .readOnly, abilities: Set<IosAbility> = [.contacts]) -> OwnerState {
        OwnerState.initial.with(
            hasFinishedWelcome: true,
            deviceAbilities: [.contacts, .calendar],
            agents: [agentId: AgentAccess.buildAtSignIn(mode: mode, abilities: abilities)]
        )
    }

    private func call(_ argv: [String]) throws -> IosCommandCall {
        try IosCommandCall.parse(argv: argv)
    }

    @Test func anOwnerIsSetUpOnceTheWelcomeEndsOrAnAgentConnects() {
        let agent = AgentAccess(record: .build(.careful), abilities: [], pause: .on)
        #expect(!OwnerState.initial.isSetUp)
        #expect(OwnerState.initial.with(hasFinishedWelcome: true).isSetUp)
        #expect(OwnerState.initial.with(agents: ["a": agent]).isSetUp)
    }

    @Test func turningADeviceAbilityOnNeedsBiometricAndOffDoesNot() {
        let state = stateWithAgent()
        #expect(state.planShare(.photos, with: []).needsBiometric)
        let off = state.planStopSharing(.contacts)
        #expect(!off.needsBiometric)
        #expect(off.after.deviceAbilities == [.calendar])
        #expect(off.notes == [OwnerAuditNote(action: .abilityOff, detail: "This phone: Contacts")])
    }

    @Test func aRemovedConnectionLosesItsRecordAndNothingElseChanges() {
        let state = stateWithAgent()
        let both = state.with(agents: state.agents.merging(["c2": AgentAccess.buildAtSignIn(mode: .careful, abilities: [])]) { $1 })
        let change = both.planRemoved(connectionIds: [agentId, "gone"])
        #expect(change.after == both.with(agents: ["c2": AgentAccess.buildAtSignIn(mode: .careful, abilities: [])]))
        #expect(!change.needsBiometric)
        #expect(change.notes.isEmpty)
        #expect(!change.after.planRemoved(connectionIds: [agentId]).isChange)
    }

    @Test func movingUpAModeNeedsBiometricAndMovingDownDoesNot() {
        let state = stateWithAgent(mode: .readOnly)
        let up = state.planMode(.careful, connectionId: agentId, name: "Claude")
        #expect(up.needsBiometric)
        let down = up.after.planMode(.readOnly, connectionId: agentId, name: "Claude")
        #expect(!down.needsBiometric)
        #expect(down.after.findAgent(agentId)?.record == AgentRecord.build(.readOnly))
    }

    @Test func lettingAnAgentAskToChangeNeedsBiometricAndStoppingItDoesNot() {
        let state = stateWithAgent()
        #expect(state.findAgent(agentId)?.canAskToChange == false)
        let on = state.planAgentChanges(isOn: true, connectionId: agentId, name: "Claude")
        #expect(on.needsBiometric)
        #expect(on.notes == [OwnerAuditNote(action: .changesOn, detail: "Claude")])
        let off = on.after.planAgentChanges(isOn: false, connectionId: agentId, name: "Claude")
        #expect(!off.needsBiometric)
        #expect(off.notes == [OwnerAuditNote(action: .changesOff, detail: "Claude")])
        #expect(!off.after.planAgentChanges(isOn: false, connectionId: agentId, name: "Claude").isChange)
    }

    @Test func otherOwnerChangesKeepTheChangeChoice() {
        let on = stateWithAgent().planAgentChanges(isOn: true, connectionId: agentId, name: "Claude").after
        let after = on.planMode(.careful, connectionId: agentId, name: "Claude").after
            .planAgentAbility(.calendar, isOn: true, connectionId: agentId, name: "Claude").after
            .planAgentPause(true, connectionId: agentId, name: "Claude", atMs: 1).after
        #expect(after.findAgent(agentId)?.canAskToChange == true)
    }

    @Test func resumingNeedsBiometricAndPausingDoesNot() {
        let paused = stateWithAgent().planPauseEverything(atMs: 5)
        #expect(!paused.needsBiometric)
        #expect(paused.after.pause == .paused(atMs: 5))
        #expect(paused.after.planResumeEverything().needsBiometric)
        let agentPaused = stateWithAgent().planAgentPause(true, connectionId: agentId, name: "Claude", atMs: 9)
        #expect(!agentPaused.needsBiometric)
        #expect(agentPaused.after.planAgentPause(false, connectionId: agentId, name: "Claude", atMs: 10).needsBiometric)
    }

    @Test func reconnectingAppliesReviewedAccessWithoutLiftingAPause() {
        let paused = stateWithAgent().planAgentPause(true, connectionId: agentId, name: "Claude", atMs: 9).after
        let choice = AgentAccess.buildAtSignIn(mode: .careful, abilities: [.calendar])
        let updated = paused.planSignIn(connectionId: agentId, name: "Claude", access: choice).after
        #expect(updated.findAgent(agentId) == choice.with(pause: .paused(atMs: 9)))
    }

    @Test func connectingTurnsOnOnlyWhatWasAskedForAndFinishesSetUp() {
        let started = OwnerState.initial.with(deviceAbilities: [.contacts])
        let access = AgentAccess.buildAtSignIn(mode: .readOnly, abilities: [.photos])
        let change = started.planSignIn(connectionId: agentId, name: "Claude", access: access, turningOn: [.photos])
        #expect(change.needsBiometric)
        #expect(change.after.hasFinishedWelcome)
        #expect(change.after.deviceAbilities == [.contacts, .photos])
        #expect(change.after.findAgent(agentId) == access)
        #expect(change.notes == [
            OwnerAuditNote(action: .abilityOn, detail: "This phone: Photos"),
            OwnerAuditNote(action: .modeSet, detail: "Claude: Read only"),
            OwnerAuditNote(action: .abilityOn, detail: "Claude: Photos"),
        ])
    }

    @Test func connectingWithNothingSharedFinishesSetUpAndTurnsNothingOn() {
        let access = AgentAccess.buildAtSignIn(mode: .readOnly, abilities: [])
        let change = OwnerState.initial.planSignIn(connectionId: agentId, name: "Claude", access: access)
        #expect(change.after.hasFinishedWelcome)
        #expect(change.after.deviceAbilities.isEmpty)
        #expect(change.notes.map(\.action) == [.modeSet])
    }

    @Test func connectingRecordsNothingForAnAbilityThatWasAlreadyOn() {
        let access = AgentAccess.buildAtSignIn(mode: .readOnly, abilities: [.contacts])
        let change = stateWithAgent().planSignIn(connectionId: "c2", name: "Claude", access: access, turningOn: [.contacts])
        #expect(change.notes.map(\.detail) == ["Claude: Read only", "Claude: Contacts"])
    }

    @Test func connectingCanNotTurnOnAppleHealthWithoutItsAgreement() {
        let access = AgentAccess.buildAtSignIn(mode: .readOnly, abilities: [])
        let change = OwnerState.initial.planSignIn(connectionId: agentId, name: "Claude", access: access, turningOn: [.health])
        #expect(change.after.deviceAbilities.isEmpty)
        #expect(change.after.healthConsent == nil)
    }

    @Test func aRepeatedChangeIsNoChange() {
        let state = stateWithAgent()
        #expect(!state.planShare(.contacts, with: []).isChange)
        #expect(!state.planMode(.readOnly, connectionId: agentId, name: "Claude").isChange)
        #expect(!state.planResumeEverything().isChange)
    }

    @Test func theGateFollowsTheOwnerState() throws {
        let state = stateWithAgent()
        let search = try call(["contacts", "search", "Ann"])
        #expect(state.decide(call: search, connectionId: agentId) == .run)
        #expect(state.decide(call: search, connectionId: "unknown") == .refuse(.agentPaused))
        let paused = state.planPauseEverything(atMs: 1).after
        #expect(paused.decide(call: search, connectionId: agentId) == .refuse(.pausedEverywhere))
        let deviceOff = state.planStopSharing(.contacts).after
        #expect(deviceOff.decide(call: search, connectionId: agentId) == .refuse(.deviceAbilityOff(.contacts)))
        let events = try call(["calendar", "events"])
        #expect(state.decide(call: events, connectionId: agentId) == .refuse(.agentAbilityOff(.calendar)))
    }

    @Test func disconnectRemovesTheAgentAndRecordsARevoke() {
        let change = stateWithAgent().planDisconnect(connectionId: agentId, name: "Claude")
        #expect(change.after.agents.isEmpty)
        #expect(change.notes.map(\.action) == [.revoke])
    }

    @Test func ownerStateSurvivesAJsonRoundTrip() throws {
        let state = stateWithAgent().planPauseEverything(atMs: 42).after
        let data = try JSONEncoder().encode(state)
        #expect(try JSONDecoder().decode(OwnerState.self, from: data) == state)
    }

    @Test func modeViewLabelsNameCustomModes() {
        #expect(ModeView.named(.careful).label == "Careful")
        #expect(ModeView.custom(sameAs: .careful).label == "Custom, same as Careful")
        #expect(ModeView.custom(sameAs: nil).label == "Custom")
    }
}
