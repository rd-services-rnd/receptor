import Testing
@testable import ReceptorCore

@Suite struct SignInCompletionTests {
    private static let approvedAtMs: Int64 = 1_000_000
    private let clock = ManualClock(nowMs: approvedAtMs)

    private func decide(_ progress: SignInProgress = .approved, returnedAtMs: Int64 = approvedAtMs) -> SignInCompletion {
        SignInCompletion.decide(progress, approvedAtMs: Self.approvedAtMs, returnedAtMs: returnedAtMs, nowMs: clock.nowMs())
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
        #expect(decide(.connected) == .finished)
    }

    @Test func aSignInTheAppHasNotCollectedIsStillWaitedFor() {
        #expect(decide(.signedIn) == .waiting(checkAgainInMs: AuthServer.codeTtlMs + 1))
        clock.set(Self.approvedAtMs + AuthServer.codeTtlMs + 1)
        #expect(decide(.signedIn) == .unfinished)
    }

    @Test func comingBackLateGivesTheServerTimeToSayTheAppIsReady() {
        let returnedAtMs = Self.approvedAtMs + AuthServer.codeTtlMs * 5
        clock.set(returnedAtMs)
        #expect(decide(.signedIn, returnedAtMs: returnedAtMs) == .waiting(checkAgainInMs: SignInCompletion.reportWaitMs + 1))
        #expect(decide(returnedAtMs: returnedAtMs) == .unfinished)
        clock.set(returnedAtMs + SignInCompletion.reportWaitMs + 1)
        #expect(decide(.signedIn, returnedAtMs: returnedAtMs) == .unfinished)
    }

    @Test func aPromptCompletionFinishesAtOnce() {
        #expect(decide(.connected) == .finished)
    }
}
