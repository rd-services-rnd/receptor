import Testing
@testable import ReceptorCore

@Suite struct SignInCompletionTests {
    private static let approvedAtMs: Int64 = 1_000_000
    private let clock = ManualClock(nowMs: approvedAtMs)

    private func decide(isSignedIn: Bool = false) -> SignInCompletion {
        SignInCompletion.decide(isSignedIn: isSignedIn, approvedAtMs: Self.approvedAtMs, nowMs: clock.nowMs())
    }

    @Test func anApprovedSignInWaitsForAsLongAsItsCodeWorks() {
        #expect(decide() == .waiting(checkAgainInMs: AuthServer.codeTtlMs + 1))
        clock.set(Self.approvedAtMs + AuthServer.codeTtlMs)
        #expect(decide() == .waiting(checkAgainInMs: 1))
    }

    @Test func anApprovedSignInIsUnfinishedOnceItsCodeHasExpired() {
        clock.set(Self.approvedAtMs + AuthServer.codeTtlMs + 1)
        #expect(decide() == .unfinished)
    }

    @Test func aCompletionSeenAfterTheCodeExpiredStillWins() {
        clock.set(Self.approvedAtMs + AuthServer.codeTtlMs * 2)
        #expect(decide() == .unfinished)
        #expect(decide(isSignedIn: true) == .finished)
    }

    @Test func aPromptCompletionFinishesAtOnce() {
        #expect(decide(isSignedIn: true) == .finished)
    }
}
