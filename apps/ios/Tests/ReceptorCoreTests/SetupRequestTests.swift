import Testing
@testable import ReceptorCore

@Suite struct SetupRequestTests {
    private let request = SetupRequest.open(id: "p1", app: .claude)

    private func check(_ request: SetupRequest, isStillOpen: Bool = false, connection: Connection? = nil, afterMs: Int64 = 0) -> SetupRequest.State {
        request.checking(isStillOpen: isStillOpen, connection: connection, nowMs: SetupFixture.nowMs + afterMs).state
    }

    @Test func aRequestThatIsGoneHasRunOut() {
        #expect(check(request, isStillOpen: true) == .open)
        #expect(check(request) == .ended(.ranOut))
    }

    @Test func approvedIsNotConnectedUntilTheAppSignsIn() {
        let approved = request.approving(SetupFixture.buildApproval())
        #expect(check(approved, connection: SetupFixture.buildConnection(signedInAt: nil)) == approved.state)
        #expect(check(approved, connection: SetupFixture.buildConnection(signedInAt: 1)) == .connected(connectionId: "c1"))
        #expect(check(approved, afterMs: AuthServer.codeTtlMs + 1) == .ended(.notFinished))
    }

    @Test func anEarlierSignInOfTheSameAppDoesNotCount() {
        let approved = request.approving(SetupFixture.buildApproval())
        for other in [
            SetupFixture.buildConnection(grant: "earlier", signedInAt: 1),
            SetupFixture.buildConnection(id: "c2", signedInAt: 1),
        ] {
            #expect(check(approved, connection: other) == approved.state)
        }
    }

    @Test(arguments: SetupEnding.allCases)
    func whatHasEndedStaysEnded(ending: SetupEnding) {
        let ended = request.ending(ending)
        #expect(ended.state == .ended(ending))
        #expect(ended.approving(SetupFixture.buildApproval()) == ended)
        #expect(ended.ending(.ranOut) == ended)
        #expect(check(ended, isStillOpen: true, connection: SetupFixture.buildConnection(signedInAt: 1)) == ended.state)
    }

    @Test func choosingAnotherAppLeavesTheEarlierRequestBehind() {
        let waiting = SetupFixture.claude.withRequest(request)
        #expect(waiting.currentRequest == request)
        let back = SetupFixture.build(waiting).goingBack()
        #expect(back?.currentRequest == nil)
        #expect(back?.choosing(.app(.claude)).currentRequest == request)
        #expect(back?.choosing(.app(.chatGpt)).request == nil)
        #expect(waiting.choosing(.computer).currentRequest == request)
    }
}
