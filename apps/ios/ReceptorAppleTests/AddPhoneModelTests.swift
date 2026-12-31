import ReceptorCore
import ReceptorProtocol
import Testing
@testable import Receptor

@MainActor
struct AddPhoneModelTests {
    private typealias Fixture = AddPhoneFixture

    private func addAndApprove(
        _ fixture: Fixture, replacing phone: AgentPhone? = nil, beforeApproval: (PendingAuthorization) async -> Void = { _ in }
    ) async throws -> PendingAuthorization {
        await fixture.addPhone.check(.claude)
        async let adding: Void = fixture.addPhone.add(replacing: phone)
        let pending = try await fixture.signIn.waitForSignIn()
        await beforeApproval(pending)
        #expect(await fixture.approve(pending) == .proven)
        await adding
        return pending
    }

    @Test func aPhoneThatIsNotInTheConnectionGetsTheChoice() async throws {
        let fixture = try Fixture(PretendPhoneAgents(lists: [Fixture.buildList([Fixture.old])]))
        await fixture.addPhone.check(.claude)

        guard case .choose(let choice) = fixture.addPhone.step else {
            Issue.record("No choice was offered")
            return
        }
        #expect(choice.onlyOther == Fixture.old)
        #expect(choice.isReplaceFirst)
    }

    @Test(arguments: [
        (PhoneAgentsAnswer<[PhoneAgent]>.unsupported, AddPhoneStep.unsupported),
        (.lost, .failed),
        (.done([]), .notAdded),
        (AddPhoneFixture.buildList([AddPhoneFixture.this]), .isHere),
        (AddPhoneFixture.buildList([AddPhoneFixture.old], state: .signedOut), .connectAgain),
    ])
    func everyOtherAnswerLeadsToItsOwnPage(answer: PhoneAgentsAnswer<[PhoneAgent]>, expected: AddPhoneStep) async throws {
        let fixture = try Fixture(PretendPhoneAgents(lists: [answer]))
        await fixture.addPhone.check(.claude)
        #expect(fixture.addPhone.step == expected)
    }

    @Test func addingNeedsTheOwnersApprovalAndThenConnectsThisPhone() async throws {
        let agents = PretendPhoneAgents(lists: [Fixture.buildList([Fixture.old])])
        let fixture = try Fixture(agents)
        let pending = try await addAndApprove(fixture)

        #expect(pending.isStartedHere)
        #expect(fixture.owner.biometric.askCount == 1)
        #expect(await agents.replaced == [nil])
        #expect(fixture.addPhone.step == .isHere)
        #expect(fixture.addPhone.notice == nil)
        #expect(!fixture.addPhone.isAdding)
        #expect(fixture.owner.model.approvedSignIn?.isStartedHere == true)
    }

    @Test func addingThisPhoneEndsSettingUpAndKeepsTheQuestion() async throws {
        let fixture = try Fixture(PretendPhoneAgents(lists: [Fixture.buildList([Fixture.old])]))
        let question = try #require(SetupQuestion.all.first)
        fixture.owner.startSetup(question, app: .claude)
        var finished: [SignInResult] = []
        fixture.owner.model.onSetupFinished = { finished.append($0) }

        _ = try await addAndApprove(fixture)

        #expect(finished.map(\.question) == [question])
        #expect(fixture.owner.model.shownSetup == nil)
        #expect(fixture.owner.model.setupPlace.waitingQuestion?.question == question)
    }

    @Test func comingBackChecksAgainAndAFailedCheckKeepsThePage() async throws {
        let fixture = try Fixture(PretendPhoneAgents(lists: [
            Fixture.buildList([Fixture.old]), .lost, Fixture.buildList([Fixture.old, Fixture.this]),
        ]))
        await fixture.addPhone.check(.claude)
        let before = fixture.addPhone.step
        await fixture.addPhone.check(.claude)
        #expect(fixture.addPhone.step == before)
        await fixture.addPhone.check(.claude)
        #expect(fixture.addPhone.step == .isHere)
    }

    @Test func theListOfPhonesClosesOnceThereIsNoLongerAListToOffer() async throws {
        let plain = AgentPhone(device: "pixel", name: "Pixel", lastSeenAtMs: nil)
        let fixture = try Fixture(PretendPhoneAgents(lists: [
            Fixture.buildList([plain, Fixture.tablet]), Fixture.buildList([Fixture.tablet]),
        ]))
        let model = fixture.owner.model
        fixture.owner.startSetup(nil, app: .claude)
        await fixture.addPhone.check(.claude)
        model.changeSetup(try #require(model.shownSetup).choosing(.replacePhone))
        await fixture.addPhone.check(.claude)
        #expect(model.shownSetup?.isPickingPhone == false)
        #expect(model.shownSetup?.app == .claude)
    }

    @Test func addingThisPhoneIsAnnouncedOnce() async throws {
        let agents = PretendPhoneAgents(lists: [Fixture.buildList([Fixture.old])])
        let fixture = try Fixture(agents)
        let signIn = fixture.signIn
        let model = fixture.owner.model
        var told: [String] = []
        model.onAgentReady = { _, name in told.append(name) }
        _ = try await addAndApprove(fixture) { pending in
            await agents.setBeforeFinish {
                let reply = try? await signIn.redeem(pending: pending, verifier: SignInFixture.verifier, isCollected: false)
                #expect(reply?.status == 200)
            }
        }
        #expect(told == ["Claude"])

        let id = try #require(model.approvedSignIn?.connectionId)
        model.markConnectionReady(try #require(model.oauthStore.findConnection(id: id)?.hostedRef))
        #expect(told == ["Claude"])
    }

    @Test func theRequestSaysWhatAReplacementEnds() async throws {
        let agents = PretendPhoneAgents(lists: [Fixture.buildList([Fixture.old, Fixture.tablet])])
        let fixture = try Fixture(agents)
        _ = try await addAndApprove(fixture, replacing: Fixture.tablet)

        #expect(await agents.replaced == ["tablet"])
        #expect(fixture.owner.model.phoneAsk?.verb == "Replace")
        #expect(fixture.owner.model.phoneAsk?.replacing?.phone.contains("Tablet") == true)
    }

    @Test func decliningLeavesTheChoiceAsItWas() async throws {
        let fixture = try Fixture(PretendPhoneAgents(lists: [Fixture.buildList([Fixture.old])]))
        await fixture.addPhone.check(.claude)
        let before = fixture.addPhone.step
        async let adding: Void = fixture.addPhone.add()
        let pending = try await fixture.signIn.waitForSignIn()
        fixture.owner.model.declineSignIn(id: pending.id)
        await adding

        #expect(fixture.addPhone.step == before)
        #expect(fixture.addPhone.notice == nil)
        #expect(fixture.owner.model.oauthStore.listConnections().isEmpty)
    }

    @Test(arguments: [true, false])
    func aConnectionReceptorDidNotSaveIsEndedHereToo(isCollected: Bool) async throws {
        let agents = PretendPhoneAgents(lists: [Fixture.buildList([Fixture.old])], finished: .lost)
        let fixture = try Fixture(agents)
        let signIn = fixture.signIn
        _ = try await addAndApprove(fixture) { pending in
            guard isCollected else { return }
            await agents.setBeforeFinish {
                let reply = try? await signIn.redeem(pending: pending, verifier: SignInFixture.verifier, isCollected: false)
                #expect(reply?.status == 200)
            }
        }

        #expect(fixture.owner.model.oauthStore.listConnections().isEmpty)
        #expect(fixture.owner.model.approvedSignIn == nil)
        #expect(fixture.addPhone.notice == "We couldn’t reach Receptor. Check your connection, then try again.")
    }

    @Test func aLostAnswerThatDidConnectThePhoneCountsAsConnected() async throws {
        let fixture = try Fixture(PretendPhoneAgents(
            lists: [Fixture.buildList([Fixture.old]), Fixture.buildList([Fixture.old, Fixture.this])], finished: .lost
        ))
        _ = try await addAndApprove(fixture)

        #expect(fixture.addPhone.step == .isHere)
        #expect(fixture.addPhone.notice == nil)
        #expect(fixture.owner.model.oauthStore.listConnections().count == 1)
    }

    @Test func aRefusedStartAsksForNoApprovalAndSaysWhy() async throws {
        let fixture = try Fixture(PretendPhoneAgents(
            lists: [Fixture.buildList([Fixture.old])], started: .refused(.updateNeeded)
        ))
        await fixture.addPhone.check(.claude)
        await fixture.addPhone.add()

        #expect(fixture.owner.biometric.askCount == 0)
        #expect(fixture.addPhone.notice?.hasPrefix("Update Receptor") == true)
    }
}
