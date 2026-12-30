import Testing
@testable import ReceptorCore

@Suite struct SignInCompletionTests {
    private static let approvedAtMs: Int64 = 1_000_000
    private let clock = ManualClock(nowMs: approvedAtMs)

    private func decide(_ handover: SignInHandover? = nil) -> SignInCompletion {
        SignInCompletion.decide(handover, approvedAtMs: Self.approvedAtMs, nowMs: clock.nowMs())
    }

    private func build(path: SignInPath, signedInAt: Int64?, lastUsedAt: Int64 = 1) -> Connection {
        Connection(
            id: "c1", clientId: "app", clientName: "Claude", redirectUri: "https://app.example/callback", grant: "rg_1",
            createdAt: 1, lastUsedAt: lastUsedAt, signedInAt: signedInAt, path: path
        )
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
        #expect(decide(.collected) == .finished)
    }

    @Test func aSignInTheRelayHoldsWaitsWithoutATimeLimit() {
        clock.set(Self.approvedAtMs + AuthServer.codeTtlMs * 10)
        #expect(decide(.heldByRelay) == .waitingForRelay)
    }

    @Test func aCollectedSignInFinishesAtOnceAndAnEndedOneNever() {
        #expect(decide(.collected) == .finished)
        #expect(decide(.ended) == .unfinished)
    }

    @Test func aRelaySignInIsCollectedOnceItsOwnRefIsReadyOrItIsUsed() throws {
        let held = build(path: .receptorAddress, signedInAt: 5)
        let ref = try #require(held.hostedRef)
        let other = try ConnectionRef.parse(String(repeating: "0", count: 32))
        #expect(held.findHandover(ready: [], isActive: true) == .heldByRelay)
        #expect(held.findHandover(ready: [other], isActive: true) == .heldByRelay)
        #expect(held.findHandover(ready: [ref], isActive: true) == .collected)
        #expect(build(path: .receptorAddress, signedInAt: 5, lastUsedAt: 6).findHandover(ready: [], isActive: true) == .collected)
        #expect(held.findHandover(ready: [], isActive: false) == .ended)
    }

    @Test func aSignInOnThisPhoneIsCollectedAsSoonAsItSignsIn() {
        #expect(build(path: .thisPhone, signedInAt: nil).findHandover(ready: [], isActive: true) == nil)
        #expect(build(path: .thisPhone, signedInAt: 5).findHandover(ready: [], isActive: true) == .collected)
    }
}
