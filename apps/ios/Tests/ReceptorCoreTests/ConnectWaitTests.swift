import Testing
@testable import ReceptorCore

@Suite struct ConnectWaitTests {
    private func decide(
        waitingFor app: ConnectApp,
        connected clientName: String,
        pairedApp: ConnectApp? = nil,
        earlierSignInId: String? = nil
    ) -> ConnectWait.Progress {
        ConnectWait(app: app, earlierSignInId: earlierSignInId, earlierApprovalId: nil)
            .decide(finished: FinishedSignIn(id: "s1", clientName: clientName, pairedApp: pairedApp))
    }

    @Test func thePageWaitsUntilASignInFinishes() {
        #expect(ConnectWait(app: .claude, earlierSignInId: nil, earlierApprovalId: nil).decide(finished: nil) == .waiting)
    }

    @Test func thePageShowsTheSignInItWasPairedWith() {
        #expect(decide(waitingFor: .claude, connected: "Claude", pairedApp: .claude) == .showConnected)
        #expect(decide(waitingFor: .other, connected: "Claude", pairedApp: .other) == .showConnected)
    }

    @Test func thePageStopsWaitingWhenItsAppConnectedWithoutBeingPaired() {
        #expect(decide(waitingFor: .claude, connected: "Claude") == .leave)
        #expect(decide(waitingFor: .other, connected: "Some app") == .leave)
        #expect(decide(waitingFor: .other, connected: "Claude") == .leave)
    }

    @Test func thePageKeepsWaitingWhenAnotherAppConnects() {
        #expect(decide(waitingFor: .chatGpt, connected: "Claude") == .waiting)
        #expect(decide(waitingFor: .claude, connected: "Claude Code") == .waiting)
    }

    @Test func onlyAnApprovalMadeDuringTheWaitCounts() {
        let wait = ConnectWait(app: .claude, earlierSignInId: nil, earlierApprovalId: "a1")
        #expect(!wait.hasApproved(nil))
        #expect(!wait.hasApproved("a1"))
        #expect(wait.hasApproved("a2"))
    }

    @Test func aSignInFromBeforeTheWaitDoesntEndIt() {
        #expect(decide(waitingFor: .claude, connected: "Claude", pairedApp: .claude, earlierSignInId: "s1") == .waiting)
        #expect(decide(waitingFor: .claude, connected: "Claude", earlierSignInId: "s0") == .leave)
    }
}
