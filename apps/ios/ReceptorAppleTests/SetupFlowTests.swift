import ReceptorCore
import Testing
@testable import Receptor

@MainActor
struct SetupFlowTests {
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
        #expect(fixture.model.state.hasFinishedWelcome)
        #expect(fixture.model.setupProgress == .empty)
    }

    @Test func connectingWithNoQuestionTurnsNothingOnAndAsksIosNothing() async throws {
        let fixture = try AskOnSwitchFixture()
        defer { fixture.temporary.delete() }

        #expect(try await connect(fixture, question: nil) == .proven)

        #expect(fixture.totalAsks == 0)
        #expect(fixture.biometric.askCount == 1)
        #expect(fixture.model.state.usableDeviceAbilities.isEmpty)
        #expect(fixture.model.agents.map(\.access.abilities) == [[]])
        #expect(fixture.model.state.hasFinishedWelcome)
    }

    @Test(arguments: SetupQuestion.all, [IosAccess.notAsked, .denied, .restricted])
    func aRefusalConnectsNothingAndLeavesTheSignInOpen(question: SetupQuestion, access: IosAccess) async throws {
        let fixture = try AskOnSwitchFixture(access, afterAsk: .denied)
        defer { fixture.temporary.delete() }
        fixture.model.startSetup(question)
        let pending = try await askToSignIn(fixture)

        #expect(await approve(fixture, pending, turningOn: question.ability) == .refusedByIos)
        #expect(fixture.countAsks(question.ability) == (access == .notAsked ? 1 : 0))
        #expect(fixture.biometric.askCount == 0)
        #expect(fixture.model.agents.isEmpty)
        #expect(fixture.model.refusedByIos == [question.ability])
        #expect(fixture.model.pendingSignIn?.id == pending.id)
        #expect(fixture.model.setupProgress.question == question)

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

    @Test func aCancelledFaceIdSavesNothingAndSetUpGoesOn() async throws {
        let fixture = try AskOnSwitchFixture(biometric: .cancelled)
        defer { fixture.temporary.delete() }

        #expect(try await connect(fixture, question: Self.photos) == .notProven(.cancelled))
        #expect(fixture.model.state.usableDeviceAbilities.isEmpty)
        #expect(fixture.model.agents.isEmpty)
        #expect(!fixture.model.state.hasFinishedWelcome)
        #expect(fixture.model.setupProgress.question == Self.photos)
    }

    @Test func aDeclinedSignInKeepsTheQuestionForTheNextTry() async throws {
        let fixture = try AskOnSwitchFixture()
        defer { fixture.temporary.delete() }
        fixture.model.startSetup(Self.photos)
        let pending = try await askToSignIn(fixture)

        fixture.model.declineSignIn(id: pending.id)

        #expect(fixture.model.agents.isEmpty)
        #expect(fixture.totalAsks == 0)
        #expect(fixture.model.setupProgress.question == Self.photos)
    }

    @Test func notificationsAreOfferedOnlyAfterAnAgentHasHadAnAnswer() throws {
        let fixture = try AskOnSwitchFixture()
        defer { fixture.temporary.delete() }
        fixture.connect(["claude": [.photos]])
        #expect(!fixture.model.hasAnsweredAnAgent)

        for (actor, outcome) in [("claude", CommandAskAnswer.declined.auditOutcome), ("gone", AuditLog.okOutcome)] {
            fixture.model.audit.record(actor: actor, action: OwnerAuditAction.cmd.key, detail: "receptor photos list", outcome: outcome)
        }
        fixture.model.refresh()
        #expect(!fixture.model.hasAnsweredAnAgent)

        fixture.model.audit.record(
            actor: "claude", action: OwnerAuditAction.cmd.key, detail: "receptor photos list", outcome: AuditLog.okOutcome
        )
        fixture.model.refresh()
        #expect(fixture.model.hasAnsweredAnAgent)
    }

    @Test func setUpContinuesWhereItStoppedAfterIosEndsReceptor() throws {
        let fixture = try AskOnSwitchFixture()
        defer { fixture.temporary.delete() }
        fixture.model.startSetup(Self.photos)
        fixture.model.chooseSetupApp(.claude)

        fixture.model.setupStore = fixture.buildSetupStore()

        #expect(fixture.model.setupProgress.isStarted)
        #expect(fixture.model.setupProgress.question == Self.photos)
        #expect(fixture.model.setupProgress.app == .claude)
    }

    @Test func anOwnerWhoHasFinishedNeverContinuesSetUp() throws {
        let fixture = try AskOnSwitchFixture()
        defer { fixture.temporary.delete() }
        fixture.model.startSetup(Self.photos)
        fixture.save(OwnerFixture.buildState())

        #expect(fixture.model.setupProgress == .empty)
        fixture.model.chooseSetupApp(.chatGpt)
        #expect(fixture.model.setupProgress == .empty)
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
        fixture.model.startSetup(Self.photos)
        fixture.connect(["earlier": [.contacts]], device: [.contacts])
        fixture.save(fixture.model.state.with(hasFinishedWelcome: false))

        #expect(fixture.model.state.isSetUp)
        #expect(fixture.model.setupProgress == .empty)
    }

    @Test func theAskPageShowsTheQuestionOnlyWhenItCanBeAnswered() {
        func build(_ abilities: [IosAbility], question: SetupQuestion?) -> String {
            SignInResult(name: "Claude", app: .claude, mode: .atSignIn, abilities: abilities, question: question).prompt
        }
        #expect(build([.photos], question: Self.photos) == Self.photos?.prompt)
        #expect(build([.contacts], question: Self.photos) == IosAbility.contacts.examplePrompt)
        #expect(build([], question: Self.photos) == SetupPrompt.helpMeChoose)
        #expect(build([], question: nil) == SetupPrompt.helpMeChoose)
    }

    private func connect(_ fixture: AskOnSwitchFixture, question: SetupQuestion?) async throws -> OwnerProof {
        fixture.model.startSetup(question)
        return await approve(fixture, try await askToSignIn(fixture), turningOn: question?.ability)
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

    @Test func theConnectedNoteSaysWhatTheAgentCanUse() {
        func build(_ abilities: [IosAbility]) -> String {
            SignInResult(name: "Claude", app: .claude, mode: .atSignIn, abilities: abilities, question: nil).summary
        }

        #expect(build([.calendar]) == "\(ModeOption.atSignIn.label). It can use Calendar.")
        #expect(build([]) == "It can’t see anything on this \(DeviceWord.noun) yet.")
    }
}
