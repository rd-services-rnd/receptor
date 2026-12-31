import Foundation
import ReceptorProtocol
import Testing
@testable import ReceptorCore

private struct NoWaitSleeper: GatewaySleeper {
    func sleep(milliseconds: Int64) async throws {}
}

@Suite struct PhoneAdditionTests {
    private let harness = PhoneHttpHarness(metadata: ClientMetadataFetchTests.build(), isPairingOpen: false, pollWaitMs: 1_000)

    private func run(
        _ agents: FakePhoneAgents, replacing phone: AgentPhone? = nil, deciding approve: Bool? = true
    ) async -> PhoneAdditionOutcome {
        let addition = PhoneAddition(agents: agents, router: harness.router, base: PhoneHttpHarness.base, sleeper: NoWaitSleeper())
        async let outcome = addition.run(PhoneAgentsFixture.buildChoice([]), replacing: phone)
        if let approve {
            guard let pending = await waitForPending() else {
                Issue.record("The owner was never asked")
                return await outcome
            }
            harness.auth.decide(pendingId: pending.id, approve: approve)
        }
        return await outcome
    }

    private func waitForPending(number: Int = 1) async -> PendingAuthorization? {
        for _ in 1...500 {
            let pendings = harness.state.listPendings()
            if pendings.count >= number { return pendings.last }
            try? await Task.sleep(for: .milliseconds(10))
        }
        return nil
    }

    @Test func theOwnersAnswerIsHandedBackOnceWithTheTicket() async throws {
        let agents = FakePhoneAgents()
        #expect(await run(agents) == .added)

        #expect(await agents.replaced == [nil])
        let finish = try #require(await agents.finishes.first)
        #expect(await agents.finishes.count == 1)
        #expect(finish.ticket == "sealed")
        let fields = PhoneHttpHarness.parseLocationQuery(finish.location)
        #expect(finish.location.hasPrefix(PhoneHttpHarness.redirect + "?"))
        #expect(fields["code"] != nil)
        #expect(fields["state"] == PhoneAgentsFixture.state)
        #expect(fields["iss"] == PhoneHttpHarness.base)
    }

    @Test func onlyTheChosenPhonesDeviceIsSentForAReplacement() async {
        let agents = FakePhoneAgents()
        #expect(await run(agents, replacing: PhoneAgentsFixture.buildPhone("pixel-2", name: "Pixel")) == .added)
        #expect(await agents.replaced == ["pixel-2"])
    }

    @Test func theRequestIsMarkedAsThisPhonesOwnAndNeedsNoOpenPairing() async {
        #expect(await run(FakePhoneAgents()) == .added)
        let pending = harness.state.listPendings()
        #expect(pending.map(\.isStartedHere) == [true])
        #expect(pending.map(\.path) == [.receptorAddress])
    }

    @Test func decliningTellsReceptorAndConnectsNothing() async {
        let agents = FakePhoneAgents(finishAnswers: [.refused(.notApproved)])
        #expect(await run(agents, deciding: false) == .cancelled)
        await agents.waitForFinish()
        #expect(await agents.finishes.allSatisfy { $0.location.contains("error=access_denied") })
        #expect(harness.auth.listConnections().isEmpty)
    }

    @Test(arguments: [2, 6])
    func aRequestLeftOpenPastItsTimeEndsByItselfSoonAfterTheReturn(minutesAway: Int64) async throws {
        let agents = FakePhoneAgents()
        let addition = PhoneAddition(agents: agents, router: harness.router, base: PhoneHttpHarness.base, sleeper: NoWaitSleeper())
        async let outcome = addition.run(PhoneAgentsFixture.buildChoice([]), replacing: nil)
        let pending = try #require(await waitForPending())
        harness.state.advance(by: minutesAway * 60_000)
        let isStillOpen = harness.state.currentNow() < pending.deadlineMs
        if isStillOpen {
            harness.auth.decide(pendingId: pending.id, approve: true)
        }

        #expect(await outcome == (isStillOpen ? .added : .cancelled))
        #expect(harness.auth.listConnections().count == (isStillOpen ? 1 : 0))
        async let again = addition.run(PhoneAgentsFixture.buildChoice([]), replacing: nil)
        harness.auth.decide(pendingId: try #require(await waitForPending(number: 2)).id, approve: true)
        #expect(await again == .added)
    }

    @Test func aPhoneThatDropsOutHandsTheSameTicketBackAgain() async {
        let agents = FakePhoneAgents(finishAnswers: [.refused(.offline), .refused(.tryLater), .done("iphone")])
        #expect(await run(agents) == .added)
        #expect(await agents.finishes.count == 3)
        #expect(Set(await agents.finishes.map(\.ticket)) == ["sealed"])
        #expect(Set(await agents.finishes.map(\.location)).count == 1)
    }

    @Test func itGivesUpWhenThePhoneStaysOffline() async {
        let agents = FakePhoneAgents(finishAnswers: [.refused(.offline)])
        #expect(await run(agents) == .refused(.offline))
        #expect(await agents.finishes.count == PhoneAddition.maxFinishTries)
    }

    @Test(arguments: [PhoneAgentsRefusal.expired, .notApproved, .unknownDevice, .full])
    func everyOtherRefusalEndsTheTicketAtOnce(refusal: PhoneAgentsRefusal) async {
        let agents = FakePhoneAgents(finishAnswers: [.refused(refusal)])
        #expect(await run(agents) == .refused(refusal))
        #expect(await agents.finishes.count == 1)
    }

    @Test func aLostAnswerIsNeverSentAgain() async {
        let agents = FakePhoneAgents(finishAnswers: [.lost])
        #expect(await run(agents) == .lost)
        #expect(await agents.finishes.count == 1)
    }

    @Test(arguments: [
        (PhoneAgentsAnswer<PhoneAdditionTicket>.refused(.full), PhoneAdditionOutcome.refused(.full)),
        (.unsupported, .unsupported),
        (.lost, .lost),
    ])
    func aRefusedStartAsksTheOwnerNothing(started: PhoneAgentsAnswer<PhoneAdditionTicket>, expected: PhoneAdditionOutcome) async {
        let agents = FakePhoneAgents(started: started)
        #expect(await run(agents, deciding: nil) == expected)
        #expect(harness.state.listPendings().isEmpty)
        #expect(await agents.finishes.isEmpty)
    }

    @Test(arguments: [
        PhoneAgentsFixture.buildQuery(redirect: "https://evil.example/callback"),
        PhoneAgentsFixture.buildQuery(redirect: "https://claude.ai.evil.example/callback"),
        PhoneAgentsFixture.buildQuery(redirect: "https://claude.ai/another/callback"),
        PhoneAgentsFixture.buildQuery(resource: "https://other.example/mcp"),
        "client_id=%",
        "",
    ])
    func aRequestForAnotherAppOrAddressIsNeverShown(query: String) async {
        let agents = FakePhoneAgents(started: .done(PhoneAdditionTicket(ticket: "sealed", authorizeQuery: query)))
        let outcome = await run(agents, deciding: nil)
        #expect(outcome != .added)
        #expect(harness.state.listPendings().isEmpty)
        #expect(await agents.finishes.allSatisfy { $0.location.contains("error=") })
    }

    @Test func aPausedPhoneRefusesItsOwnRequestToo() async {
        harness.state.setGate("Paused")
        #expect(await run(FakePhoneAgents(), deciding: nil) == .refused(.notApproved))
        #expect(harness.state.listPendings().isEmpty)
    }

    @Test(arguments: ["own-phone", "ownPhone", "gateway", "peer:own-phone"])
    func noNameFromOutsideCanMarkARequestAsThisPhonesOwn(raw: String) {
        #expect(SignInSource.parse(raw) != .ownPhone)
        #expect(SignInSource.ofPeer(raw) != .ownPhone)
    }

    @Test func aRequestThroughTheRelayIsNeverThisPhonesOwnWhateverItSays() async throws {
        let open = PhoneHttpHarness(metadata: ClientMetadataFetchTests.build())
        let marks = ["x-receptor-source": "own-phone", "source": "own-phone", "isStartedHere": "true"]
        let query = (GatewayInput.parseQuery(PhoneAgentsFixture.buildQuery()) ?? [:]).merging(marks) { first, _ in first }
        let notice = #"{"id":"\#(PhoneAgentsFixture.state)","name":"iPhone","ttlMs":100000}"#
        for headers in [marks, marks.merging(["x-receptor-approval": notice]) { first, _ in first }] {
            _ = try await PhoneHttpHarness.sendThroughGateway(
                open.buildGatewayHandler(), method: "GET", path: "/authorize", query: query, headers: headers
            )
        }
        _ = try await open.send("GET", "/authorize?" + PhoneAgentsFixture.buildQuery() + "&source=own-phone", headers: marks)
        #expect(open.state.listPendings().count == 1)
        #expect(open.state.listPendings().allSatisfy { !$0.isStartedHere })
    }
}
