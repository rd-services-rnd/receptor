import Foundation
import Testing
@testable import ReceptorCore

@Suite("Asking to use an ability") struct PermissionRequestTests {
    private static let hourMs: Int64 = 3_600_000

    private static func build(
        _ abilities: IosAbility...,
        by connectionId: String = "c1",
        id: String = "r1",
        atMs: Int64 = 0
    ) throws -> PermissionRequest {
        PermissionRequest(id: id, connectionId: connectionId, abilities: abilities, words: try .parse("to plan the week"), askedAtMs: atMs)
    }

    private static func buildAsked() throws -> PermissionRequestLog {
        PermissionRequestLog.empty.adding(try build(.calendar, .photos), nowMs: 0)
    }

    private static func parse(_ words: String...) throws -> PermissionRequestInput {
        try .parse(IosCommandCall.parse(argv: ["perms", "request"] + words).args)
    }

    @Test("Each agent has one request waiting, and asking for part of it again waits too")
    func oneAtATime() throws {
        let asked = try Self.buildAsked()
        #expect(asked.decide(try Self.build(.photos), nowMs: 1) == .waiting(asked.requests[0]))
        #expect(asked.decide(try Self.build(.photos, .location), nowMs: 1) == .busy)
        #expect(asked.decide(try Self.build(.location, by: "c2"), nowMs: 1) == .ask(try Self.build(.location, by: "c2")))
    }

    @Test("A request ends after 24 hours")
    func expiry() throws {
        let asked = try Self.buildAsked()
        #expect(asked.listOpen(nowMs: 24 * Self.hourMs - 1).count == 1)
        #expect(asked.listOpen(nowMs: 24 * Self.hourMs).isEmpty)
        #expect(asked.decide(try Self.build(.location), nowMs: 24 * Self.hourMs) == .ask(try Self.build(.location)))
    }

    @Test("Turning everything down keeps that agent quiet for an hour, whatever it asks for")
    func whollyDeclined() throws {
        let declined = try Self.buildAsked().answering(requestId: "r1", declined: [.calendar, .photos], atMs: 10)
        #expect(declined.listOpen(nowMs: 11).isEmpty)
        #expect(declined.decide(try Self.build(.calendar), nowMs: 11) == .declined(turnedDown: [.calendar, .photos], notAsked: []))
        #expect(declined.decide(try Self.build(.photos, .location), nowMs: 11) == .declined(turnedDown: [.calendar, .photos], notAsked: [.location]))
        #expect(declined.decide(try Self.build(.location, by: "c2"), nowMs: 11) == .ask(try Self.build(.location, by: "c2")))
        #expect(declined.decide(try Self.build(.calendar), nowMs: 10 + Self.hourMs) == .ask(try Self.build(.calendar)))
    }

    @Test("Turning part of it down refuses only that part for an hour")
    func partlyDeclined() throws {
        let partly = try Self.buildAsked().answering(requestId: "r1", declined: [.photos], atMs: 10)
        #expect(partly.decide(try Self.build(.photos), nowMs: 11) == .declined(turnedDown: [.photos], notAsked: []))
        #expect(partly.decide(try Self.build(.location, .photos), nowMs: 11) == .ask(try Self.build(.location)))
    }

    @Test("An ability the owner was never asked about isn't called turned down")
    func notAsked() {
        let turnedDown = PermissionRequestText.buildDeclined(ownerName: "the owner", turnedDown: [.location], notAsked: [])
        #expect(turnedDown.message == "the owner didn't turn that on.")
        #expect(turnedDown.hint == "Carry on without it, and don't ask again for an hour.")
        let paused = PermissionRequestText.buildDeclined(ownerName: "the owner", turnedDown: [.calendar, .photos], notAsked: [.location])
        #expect(paused.refusal == turnedDown.refusal)
        #expect(paused.message == "The owner wasn't asked about location. "
            + "An earlier request, for calendar, photos, was turned down, so asking for abilities is paused for up to an hour.")
        #expect(paused.hint == "Carry on without it, and don't ask for another ability for an hour. "
            + "The owner can turn it on in Receptor, under Abilities or on this agent's page.")
    }

    @Test("A request ends once its agent can use everything in it")
    func met() throws {
        let asked = try Self.buildAsked()
        #expect(asked.removingMet(nowMs: 1) { _, ability in ability == .photos } == asked)
        #expect(asked.removingMet(nowMs: 1) { agent, _ in agent == "c1" } == .empty)
        let answered = asked.answering(requestId: "r1", declined: [.photos], atMs: 1)
        #expect(answered.removingMet(nowMs: 2) { _, _ in true } == answered)
    }

    @Test("Disconnecting an agent removes only its requests")
    func disconnected() throws {
        let other = try Self.build(.location, by: "c2", id: "r2")
        #expect(try Self.buildAsked().adding(other, nowMs: 0).removing(connectionId: "c1").requests == [other])
    }

    @Test("Requests are read back as they were stored")
    func stored() throws {
        let asked = try Self.buildAsked()
        #expect(try VersionedFile.parse(VersionedFile.build(asked), as: PermissionRequestLog.self) == asked)
    }

    @Test("An ability named twice is asked for once, in the order asked")
    func order() throws {
        #expect(try Self.parse("photos", "calendar", "photos", "--why", "x").abilities == [.photos, .calendar])
    }

    @Test("A request that can't be asked says what to change")
    func usage() {
        let all = "contacts, calendar, reminders, location, photos, files, agent_notifications, camera, motion, health, shortcuts"
        #expect(throws: UsageError("Name an ability: \(all).")) { try Self.parse("--why", "x") }
        #expect(throws: UsageError("There's no ability called 'screen'. Use \(all).")) { try Self.parse("screen", "--why", "x") }
        #expect(throws: UsageError("Ask for up to 3 abilities at once.")) {
            try Self.parse("contacts", "calendar", "photos", "files", "--why", "x")
        }
        #expect(throws: UsageError("Say what you need it for with --why, for example \"to see what's on this week\".")) {
            try Self.parse("calendar")
        }
        #expect(throws: UsageError("Keep it to 120 characters.")) {
            try Self.parse("calendar", "--why", String(repeating: "a", count: 121))
        }
    }

    @Test("An ability that's off says how to ask for it")
    func hint() {
        let hint = "To ask for it, run receptor perms request calendar --why \"<what you need it for>\"."
        let refusals: [IosGateRefusal] = [.deviceAbilityOff(.calendar), .agentAbilityOff(.calendar)]
        #expect(refusals.map { $0.buildFailure(ownerName: "Alex", clientName: "Claude").hint } == [hint, hint])
        #expect(IosAccess.notAsked.buildFailure(.calendar, ownerName: "Alex").hint == hint)
        #expect(IosAccess.denied.buildFailure(.calendar, ownerName: "Alex").hint == hint)
    }

    @Test("Apple Health being off points recent steps at the step counter first")
    func healthHint() {
        let hint = "For recent steps, run receptor sensor read pedometer --days 7 instead. It needs only motion. "
            + "To ask for it, run receptor perms request health --why \"<what you need it for>\"."
        #expect(PermissionRequestText.buildAskHint(.health) == hint)
    }
}

@Suite("Turning on what an agent asked for") struct PermissionRequestPlanTests {
    private static let names = ["one": "Claude", "two": "ChatGPT"]

    private static func buildState(device: Set<IosAbility>, two: Set<IosAbility> = []) -> OwnerState {
        func build(_ abilities: Set<IosAbility>) -> AgentAccess {
            AgentAccess(record: .build(.careful), abilities: abilities, pause: .on)
        }
        return OwnerState.initial.with(deviceAbilities: device, agents: ["one": build([]), "two": build(two)])
    }

    @Test("An ability that was off on the phone stays off for the others")
    func offForOthers() {
        let state = Self.buildState(device: [.photos], two: [.calendar, .photos])
        let change = state.planPermissionRequest([.calendar, .photos], connectionId: "one", agentNames: Self.names, atMs: 5)
        #expect(change.needsBiometric)
        #expect(change.before == state)
        #expect(change.after.deviceAbilities == [.calendar, .photos])
        #expect(change.after.findAgent("one")?.abilities == [.calendar, .photos])
        #expect(change.after.findAgent("two")?.abilities == [.photos])
    }

    @Test("Apple Health records the owner's agreement")
    func health() {
        let change = Self.buildState(device: []).planPermissionRequest([.health], connectionId: "one", agentNames: Self.names, atMs: 5)
        #expect(change.after.usableDeviceAbilities == [.health])
        #expect(change.after.findAgent("two")?.abilities == [])
    }

    @Test("Nothing changes when only iOS is holding it back")
    func onlyIos() {
        let state = Self.buildState(device: [.photos], two: [.photos])
        #expect(!state.planPermissionRequest([.photos], connectionId: "two", agentNames: Self.names, atMs: 5).isChange)
    }
}
