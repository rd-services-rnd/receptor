@testable import Receptor
import ReceptorCore
import Testing

@MainActor
struct ConnectedNoticeTests {
    private let fixture: AskOnSwitchFixture
    private let signIn: SignInFixture

    @MainActor
    private final class Told {
        var names: [String] = []
    }

    private let told = Told()

    init() throws {
        fixture = try AskOnSwitchFixture()
        signIn = SignInFixture(model: fixture.model)
        fixture.model.onAgentReady = { [told] _, name in told.names.append(name) }
    }

    @Test func aNewAgentIsAnnouncedOnceHoweverOftenTheRelaySaysItIsReady() async throws {
        defer { fixture.temporary.delete() }
        let ref = try await connect()
        #expect(told.names.isEmpty)

        fixture.model.markConnectionReady(ref)
        fixture.model.markConnectionReady(ref)

        #expect(told.names == ["Claude"])
    }

    @Test func anAgentThatConnectsAgainIsAnnouncedOnlyWhileTheFirstQuestionWaits() async throws {
        defer { fixture.temporary.delete() }
        fixture.startSetup(SetupQuestion.all.first)
        let client = try await signIn.registerClient()
        fixture.model.markConnectionReady(try await connect(client))
        let agentId = try #require(fixture.model.agents.first?.id)
        fixture.model.markConnectionReady(try await connect(client))
        #expect(told.names == ["Claude", "Claude"])

        fixture.model.audit.record(
            actor: agentId, action: OwnerAuditAction.cmd.key, detail: "receptor calendar events", outcome: AuditLog.okOutcome
        )
        fixture.model.refresh()
        fixture.model.markConnectionReady(try await connect(client))

        #expect(told.names == ["Claude", "Claude"])
        #expect(fixture.model.agents.map(\.id) == [agentId])
        #expect(fixture.model.findWaitingQuestion(agentId) == nil)
    }

    @Test func nothingIsAnnouncedWhileReceptorIsPausedOrForAConnectionItDoesNotKnow() async throws {
        defer { fixture.temporary.delete() }
        fixture.model.markConnectionReady(try ConnectionRef.parse(String(repeating: "a", count: 32)))
        let ref = try await connect()
        fixture.save(fixture.model.state.with(pause: .paused(atMs: 1)))

        fixture.model.markConnectionReady(ref)

        #expect(told.names.isEmpty)
    }

    @Test func theNoticeSaysWhichAgentAndWhatToDo() {
        let notice = ConnectedNotice.build(agentId: "c1", agentName: "Claude")

        #expect(notice.id == "c1")
        #expect(notice.title == "Claude is connected")
        #expect(notice.body == "Tap to ask your first question.")
    }

    private func connect(_ client: String? = nil) async throws -> ConnectionRef {
        let registered = if let client { client } else { try await signIn.registerClient() }
        let pending = try await signIn.askToSignIn(client: registered)
        #expect(await fixture.model.approveSignIn(
            id: pending.id, mode: ModeOption.atSignIn.mode, abilities: [], turningOn: nil
        ) == .proven)
        #expect(try await signIn.redeem(pending: pending, verifier: SignInFixture.verifier, isCollected: false).status == 200)
        fixture.model.checkSignInCompletion()
        let id = try #require(fixture.model.approvedSignIn?.connectionId)
        return try #require(fixture.model.oauthStore.findConnection(id: id)?.hostedRef)
    }
}
