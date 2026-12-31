import Foundation
import ReceptorCore
import Testing
@testable import Receptor

@MainActor
struct SetupFlowTests {
    private static let helpMeChoose = "Help me set up Receptor on my iPhone."
    private static let photos = SetupQuestion.find(id: "recent-cats-dogs")

    @Test(arguments: SetupQuestion.all)
    func connectingWithAQuestionTurnsOnOnlyItsAbilityAfterOneQuestionAndOneFaceId(question: SetupQuestion) async throws {
        let fixture = try AskOnSwitchFixture()
        defer { fixture.temporary.delete() }

        #expect(try await connect(fixture, question: question) == .proven)

        #expect(fixture.askedInOrder == [question.ability])
        #expect(fixture.biometric.askCount == 1)
        #expect(fixture.model.state.usableDeviceAbilities == [question.ability])
        #expect(fixture.model.agents.map(\.access.abilities) == [[question.ability]])
        #expect(fixture.model.approvedSignIn?.question == question)
        #expect(!fixture.model.state.hasFinishedWelcome)
        #expect(fixture.model.shownSetup?.question == question)
    }

    @Test func connectingWithNoQuestionTurnsNothingOnAndAsksIosNothing() async throws {
        let fixture = try AskOnSwitchFixture()
        defer { fixture.temporary.delete() }

        #expect(try await connect(fixture, question: nil) == .proven)

        #expect(fixture.totalAsks == 0)
        #expect(fixture.biometric.askCount == 1)
        #expect(fixture.model.state.usableDeviceAbilities.isEmpty)
        #expect(fixture.model.agents.map(\.access.abilities) == [[]])
        #expect(!fixture.model.state.hasFinishedWelcome)
    }

    @Test(arguments: SetupQuestion.all, [IosAccess.notAsked, .denied, .restricted])
    func aRefusalConnectsNothingAndLeavesTheSignInOpen(question: SetupQuestion, access: IosAccess) async throws {
        let fixture = try AskOnSwitchFixture(access, afterAsk: .denied)
        defer { fixture.temporary.delete() }
        fixture.startSetup(question)
        let pending = try await askToSignIn(fixture)

        #expect(await approve(fixture, pending, turningOn: question.ability) == .refusedByIos)
        #expect(fixture.countAsks(question.ability) == (access == .notAsked ? 1 : 0))
        #expect(fixture.biometric.askCount == 0)
        #expect(fixture.model.agents.isEmpty)
        #expect(fixture.model.refusedByIos == [question.ability])
        #expect(fixture.model.pendingSignIn?.id == pending.id)
        #expect(fixture.model.shownSetup?.question == question)

        #expect(await approve(fixture, pending, turningOn: nil) == .proven)
        #expect(fixture.model.agents.map(\.access.abilities) == [[]])
        #expect(fixture.model.state.usableDeviceAbilities.isEmpty)
    }

    @Test func aFewChosenPhotosAreEnoughToConnect() async throws {
        let fixture = try AskOnSwitchFixture(afterAsk: .limited)
        defer { fixture.temporary.delete() }

        #expect(try await connect(fixture, question: Self.photos) == .proven)
        #expect(fixture.model.state.usableDeviceAbilities == [.photos])
    }

    @Test(arguments: SetupQuestion.all)
    func aCancelledFaceIdSavesNothingAndSetUpGoesOn(question: SetupQuestion) async throws {
        let fixture = try AskOnSwitchFixture(biometric: .cancelled)
        defer { fixture.temporary.delete() }

        #expect(try await connect(fixture, question: question) == .notProven(.cancelled))
        #expect(fixture.model.state.usableDeviceAbilities.isEmpty)
        #expect(fixture.model.agents.isEmpty)
        #expect(!fixture.model.state.hasFinishedWelcome)
        #expect(fixture.model.shownSetup?.question == question)
    }

    @Test(arguments: SetupQuestion.all)
    func aDeclinedSignInKeepsTheQuestionAndAppForTheNextTry(question: SetupQuestion) async throws {
        let fixture = try AskOnSwitchFixture()
        defer { fixture.temporary.delete() }
        fixture.startSetup(question, app: .claude)
        let pending = try await askToSignIn(fixture)

        fixture.model.declineSignIn(id: pending.id)
        fixture.model.setupStore = fixture.buildSetupStore()

        #expect(fixture.model.agents.isEmpty)
        #expect(fixture.totalAsks == 0)
        #expect(fixture.model.shownSetup?.question == question)
        #expect(fixture.model.shownSetup?.app == .claude)
    }

    @Test func notificationsAreOfferedOnlyAfterAnAgentHasHadAnAnswer() throws {
        let fixture = try AskOnSwitchFixture()
        defer { fixture.temporary.delete() }
        fixture.connect(["claude": [.photos]])
        #expect(!fixture.model.hasAnsweredAnAgent)

        record(fixture, "receptor photos search cats", actor: "claude", outcome: CommandAskAnswer.declined.auditOutcome)
        record(fixture, "receptor photos search cats", actor: "gone")
        record(fixture, "receptor skill", actor: "claude")
        #expect(!fixture.model.hasAnsweredAnAgent)

        record(fixture, "receptor photos search cats", actor: "claude")
        #expect(fixture.model.hasAnsweredAnAgent)
    }

    @Test(arguments: SetupQuestion.all)
    func theQuestionStaysOnHomeUntilItsFirstAnswer(question: SetupQuestion) async throws {
        let fixture = try AskOnSwitchFixture()
        defer { fixture.temporary.delete() }
        #expect(fixture.model.firstQuestion == nil)
        let agentId = try await connectAndRedeem(fixture, question: question, sharing: true)
        fixture.model.setupStore = fixture.buildSetupStore()

        #expect(fixture.model.firstQuestion?.prompt == question.buildPrompt(on: .model("iPhone")))
        #expect(fixture.model.firstQuestion?.buildAskLabel(isNamed: false) == SetupQuestion.buildAskLabel(question, agentName: nil))
        #expect(fixture.model.firstQuestion?.askLine == "“\(question.text)”")
        #expect(!fixture.model.isOneOfSeveralApps(agentId))
        record(fixture, "receptor skill", actor: agentId)
        #expect(fixture.model.firstQuestion != nil)

        record(fixture, "receptor calendar events", actor: agentId)

        #expect(fixture.model.firstQuestion == nil)
        #expect(fixture.buildSetupStore().find() == .empty)
    }

    @Test(arguments: SetupQuestion.all)
    func doneEndsTheQuestionForGoodEvenIfItWasNeverAnswered(question: SetupQuestion) async throws {
        let fixture = try AskOnSwitchFixture()
        defer { fixture.temporary.delete() }
        let agentId = try await connectAndRedeem(fixture, question: question, sharing: true)
        record(fixture, "receptor calendar events", actor: agentId, outcome: CommandAskAnswer.declined.auditOutcome)
        #expect(fixture.model.firstQuestion != nil)

        fixture.model.finishQuestion(of: "another app")
        #expect(fixture.model.firstQuestion != nil)

        fixture.model.finishQuestion(of: agentId)

        #expect(fixture.model.firstQuestion == nil)
        #expect(fixture.model.findWaitingQuestion(agentId) == nil)
        fixture.model.setupStore = fixture.buildSetupStore()
        fixture.model.refresh()
        #expect(fixture.model.firstQuestion == nil)

        _ = try await approve(fixture, askToSignIn(fixture), turningOn: nil)
        fixture.model.refresh()
        #expect(fixture.model.firstQuestion == nil)
    }

    @Test func aQuestionLeftByAnEarlierBuildGoesOnTheUpdateOnceSetUpIsOver() async throws {
        let fixture = try AskOnSwitchFixture()
        defer { fixture.temporary.delete() }
        _ = try await connectAndRedeem(fixture, question: try #require(SetupQuestion.all.first), sharing: true)
        let earlier = #"{"content":{"app":"claude","isStarted":true,"questionId":"calendar-this-month"},"version":1}"#
        try fixture.writeSetupFile(Data(earlier.utf8))

        fixture.model.setupStore = fixture.buildSetupStore()

        #expect(fixture.model.firstQuestion == nil)
        #expect(fixture.buildSetupStore().find() == .empty)
    }

    @Test(arguments: SetupQuestion.all)
    func connectingWithoutTheAbilityOffersHelpChoosingInstead(question: SetupQuestion) async throws {
        let fixture = try AskOnSwitchFixture(.denied)
        defer { fixture.temporary.delete() }
        _ = try await connectAndRedeem(fixture, question: question, sharing: false)

        #expect(fixture.model.firstQuestion?.prompt.hasPrefix(Self.helpMeChoose) == true)
        #expect(fixture.model.firstQuestion?.buildAskLabel(isNamed: false) == "Let Claude help you choose")
    }

    @Test func anOwnerFromBeforeTheQuestionsSeesNoneOnHome() throws {
        let fixture = try AskOnSwitchFixture()
        defer { fixture.temporary.delete() }
        fixture.connect(["earlier": [.calendar]], device: [.calendar])

        #expect(fixture.model.firstQuestion == nil)
    }

    @Test func aNewAgentIsConnectedAndNotUsedUntilItsFirstCall() throws {
        let fixture = try AskOnSwitchFixture()
        defer { fixture.temporary.delete() }
        let nowMs = CapabilityFixture.nowMs
        func build(lastUsedAt: Int64) -> AgentSummary {
            .build(
                connection: Connection(
                    id: "c1", clientId: "client", clientName: "Claude", redirectUri: "http://localhost/cb", grant: "g",
                    createdAt: nowMs - 1000, lastUsedAt: lastUsedAt
                ),
                access: AgentAccess(record: .build(.readOnly), abilities: [.calendar], pause: .on),
                signIn: .active
            )
        }

        #expect(build(lastUsedAt: nowMs - 1000).buildLatest(nowMs: nowMs) == "Connected just now")
        #expect(build(lastUsedAt: nowMs).buildLatest(nowMs: nowMs) == "Used just now")
        #expect(build(lastUsedAt: nowMs).buildLatest(usedWord: "Last used", nowMs: nowMs) == "Last used just now")
    }

    @Test(arguments: SetupQuestion.all)
    func setUpContinuesWhereItStoppedAfterIosEndsReceptor(question: SetupQuestion) throws {
        let fixture = try AskOnSwitchFixture()
        defer { fixture.temporary.delete() }
        fixture.startSetup(question, app: .claude)

        fixture.model.setupStore = fixture.buildSetupStore()

        #expect(fixture.model.shownSetup?.question == question)
        #expect(fixture.model.shownSetup?.app == .claude)
    }

    @Test func anOwnerWhoHasFinishedNeverContinuesSetUp() throws {
        let fixture = try AskOnSwitchFixture()
        defer { fixture.temporary.delete() }
        fixture.startSetup(Self.photos)
        fixture.save(OwnerFixture.buildState())
        fixture.model.setupStore = fixture.buildSetupStore()

        #expect(fixture.model.shownSetup == nil)
        #expect(fixture.model.setupPlace.laterAttempt == nil)
    }

    @Test func anUpdatePartWayWithNoAgentStartsSetUpAndKeepsWhatWasShared() async throws {
        let fixture = try AskOnSwitchFixture()
        defer { fixture.temporary.delete() }
        fixture.save(OwnerState(hasFinishedWelcome: false, pause: .on, deviceAbilities: [.contacts], agents: [:]))
        #expect(!fixture.model.state.isSetUp)

        #expect(try await connect(fixture, question: Self.photos) == .proven)

        #expect(fixture.model.state.usableDeviceAbilities == [.contacts, .photos])
        #expect(fixture.model.agents.map(\.access.abilities) == [[.photos]])
        #expect(fixture.askedInOrder == [.photos])
    }

    @Test func anOwnerWithAnAgentIsSetUpEvenIfTheWelcomeNeverFinished() throws {
        let fixture = try AskOnSwitchFixture()
        defer { fixture.temporary.delete() }
        fixture.startSetup(Self.photos)
        fixture.connect(["earlier": [.contacts]], device: [.contacts])
        fixture.save(fixture.model.state.with(hasFinishedWelcome: false))

        fixture.model.setupStore = fixture.buildSetupStore()

        #expect(fixture.model.state.isSetUp)
        #expect(fixture.model.shownSetup == nil)
    }

    private nonisolated static let earlierFile = #"{"content":{"app":"claude","endsWhenDone":true,"isStarted":true},"version":1}"#

    @Test(arguments: [nil, earlierFile])
    func someoneWhoFinishedBeforeStaysOnHomeWithNoAppConnected(earlierFile: String?) throws {
        let fixture = try AskOnSwitchFixture()
        defer { fixture.temporary.delete() }
        fixture.save(.initial.with(hasFinishedWelcome: true))
        if let earlierFile {
            try Data(earlierFile.utf8).write(to: fixture.temporary.folder.fileUrl(.setupProgress))
        }

        fixture.model.setupStore = fixture.buildSetupStore()

        #expect(fixture.model.shownSetup == nil)
        #expect(fixture.model.state.hasFinishedWelcome)
    }

    @Test func someoneWhoRemovedTheirOnlyAppStaysOnHome() async throws {
        let fixture = try AskOnSwitchFixture()
        defer { fixture.temporary.delete() }
        let id = try await connectAndRedeem(fixture, question: try #require(Self.photos), sharing: true)
        await fixture.model.disconnect(try #require(fixture.model.findAgent(id)))
        #expect(fixture.model.agents.isEmpty)

        fixture.model.setupStore = fixture.buildSetupStore()

        #expect(fixture.model.shownSetup == nil)
    }

    @Test func theAskPageShowsTheQuestionOnlyWhenItCanBeAnswered() {
        func build(_ abilities: [IosAbility], question: SetupQuestion?) -> String {
            SignInResult(connectionId: "c1", name: "Claude", app: .claude, abilities: abilities, question: question).prompt
        }
        #expect(build([.photos], question: Self.photos) == Self.photos?.buildPrompt(on: .model("iPhone")))
        #expect(build([.contacts], question: Self.photos) == "Use Receptor on my iPhone. \(IosAbility.contacts.examplePrompt)")
        #expect(build([], question: Self.photos).hasPrefix(Self.helpMeChoose))
        #expect(build([], question: nil).hasPrefix(Self.helpMeChoose))
    }

    private func connect(_ fixture: AskOnSwitchFixture, question: SetupQuestion?) async throws -> OwnerProof {
        fixture.startSetup(question)
        return await approve(fixture, try await askToSignIn(fixture), turningOn: question?.ability)
    }

    private func connectAndRedeem(_ fixture: AskOnSwitchFixture, question: SetupQuestion, sharing: Bool) async throws -> String {
        fixture.startSetup(question)
        let signIn = SignInFixture(model: fixture.model)
        let pending = try await signIn.askToSignIn(client: signIn.registerClient())
        #expect(await approve(fixture, pending, turningOn: sharing ? question.ability : nil) == .proven)
        #expect(try await signIn.redeem(pending: pending, verifier: SignInFixture.verifier).status == 200)
        fixture.model.checkSignInCompletion()
        #expect(fixture.model.setupPlace.attempt == nil)
        #expect(fixture.model.state.hasFinishedWelcome)
        return try #require(fixture.model.approvedSignIn?.connectionId)
    }

    private func record(
        _ fixture: AskOnSwitchFixture, _ line: String, actor: String, outcome: String = AuditLog.okOutcome
    ) {
        fixture.model.audit.record(actor: actor, action: OwnerAuditAction.cmd.key, detail: line, outcome: outcome)
        fixture.model.refresh()
    }

    private func askToSignIn(_ fixture: AskOnSwitchFixture) async throws -> PendingAuthorization {
        let signIn = SignInFixture(model: fixture.model)
        return try await signIn.askToSignIn(client: signIn.registerClient())
    }

    private func approve(
        _ fixture: AskOnSwitchFixture, _ pending: PendingAuthorization, turningOn ability: IosAbility?
    ) async -> OwnerProof {
        await fixture.model.approveSignIn(
            id: pending.id, mode: ModeOption.atSignIn.mode, abilities: Set([ability].compactMap(\.self)), turningOn: ability
        )
    }
}
