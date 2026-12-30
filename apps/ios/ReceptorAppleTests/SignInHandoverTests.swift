import Foundation
@testable import Receptor
@testable import ReceptorCore
import Testing

@MainActor
@Suite struct SignInHandoverTests {
    private let fixture: AskOnSwitchFixture
    private let signIn: SignInFixture

    private var model: OwnerModel { fixture.model }

    init() throws {
        fixture = try AskOnSwitchFixture()
        signIn = SignInFixture(model: fixture.model)
    }

    private func approve(client: String) async throws -> PendingAuthorization {
        let pending = try await signIn.askToSignIn(client: client)
        #expect(await model.approveSignIn(id: pending.id, mode: .careful, abilities: []) == .proven)
        return pending
    }

    private func approve() async throws -> PendingAuthorization {
        try await approve(client: signIn.registerClient())
    }

    @Test func aRelaySignInIsConnectedOnlyOnceItsAppHasCollectedIt() async throws {
        defer { fixture.temporary.delete() }
        model.startSetup(SetupQuestion.all.first)
        let pending = try await approve()
        #expect(model.finishingAgent != nil)

        let ref = try await signIn.redeemThroughRelay(pending: pending)
        #expect(model.redeemedSignIn == nil)
        #expect(model.finishingAgent != nil)
        #expect(model.firstQuestion == nil)

        model.markConnectionReady(ref)
        model.markConnectionReady(ref)
        #expect(model.redeemedSignIn == pending.id)
        #expect(model.finishingAgent == nil)
        #expect(model.firstQuestion != nil)
    }

    @Test func theFirstCommandAlsoShowsTheAppIsConnected() async throws {
        defer { fixture.temporary.delete() }
        let pending = try await approve()
        _ = try await signIn.redeemThroughRelay(pending: pending)
        let id = try #require(model.approvedSignIn?.connectionId)

        model.oauthStore.touchConnection(id: id, atMs: model.clock.nowMs() + 1)
        model.checkSignInCompletion()

        #expect(model.redeemedSignIn == pending.id)
    }

    @Test func aSignInTheRelayEndsIsUnfinished() async throws {
        defer { fixture.temporary.delete() }
        let pending = try await approve()
        let ref = try await signIn.redeemThroughRelay(pending: pending)

        #expect(model.applyRemote(.signOut(ref)) == .applied)

        #expect(model.unfinishedSignIn == pending.id)
        #expect(model.redeemedSignIn == nil)
        #expect(model.finishingAgent == nil)
    }

    @Test func anEarlierSignInCantFinishALaterOne() async throws {
        defer { fixture.temporary.delete() }
        let client = try await signIn.registerClient()
        let first = try await approve(client: client)
        let earlier = try await signIn.redeemThroughRelay(pending: first)
        model.markConnectionReady(earlier)

        let second = try await approve(client: client)
        model.markConnectionReady(earlier)
        #expect(model.redeemedSignIn == first.id)
        let current = try await signIn.redeemThroughRelay(pending: second)
        model.markConnectionReady(earlier)
        #expect(model.redeemedSignIn == first.id)

        model.markConnectionReady(current)
        #expect(model.redeemedSignIn == second.id)
    }

    @Test func aSignInThatArrivesWhileTheConnectPageIsOutOfSightStillEndsItsWait() async throws {
        defer { fixture.temporary.delete() }
        let wait = ConnectWait(app: .other, earlierSignInId: nil, earlierApprovalId: nil)
        model.setPairingApp(.other)
        model.setPairingApp(nil)

        let pending = try await approve()
        #expect(wait.decide(finished: model.finishedSignIn) == .waiting)
        try await signIn.finish(pending: pending)

        #expect(wait.decide(finished: model.finishedSignIn) == .leave)
    }

    @Test func anApprovedSignInTheRelayNeverCollectsIsUnfinishedUntilALateCompletionWins() async throws {
        defer { fixture.temporary.delete() }
        let pending = try await approve()
        let approval = try #require(model.approvedSignIn)
        model.approvedSignIn = ApprovedSignIn(
            pendingId: approval.pendingId,
            connectionId: approval.connectionId,
            grant: approval.grant,
            app: .claude,
            approvedAtMs: approval.approvedAtMs - AuthServer.codeTtlMs - 1
        )
        #expect(model.isFinishing(for: .claude))
        #expect(!model.isFinishing(for: .chatGpt))

        await model.waitForSignInCompletion()

        #expect(model.redeemedSignIn == nil)
        #expect(model.isUnfinished(for: .claude))
        #expect(!model.isUnfinished(for: .chatGpt))
        #expect(!model.isFinishing(for: .claude))

        try await signIn.finish(pending: pending)

        #expect(model.redeemedSignIn == pending.id)
        #expect(!model.isUnfinished(for: .claude))
    }
}
