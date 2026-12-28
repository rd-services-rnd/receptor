import ReceptorCore
import Testing
@testable import Receptor

@MainActor
struct AskOnSwitchTests {
    @Test(arguments: AskOnSwitchFixture.withPermission)
    func turningOnAnAbilityAsksIosOnceThenTheOwnerAndSaves(ability: IosAbility) async throws {
        let fixture = try AskOnSwitchFixture()
        defer { fixture.temporary.delete() }

        #expect(await fixture.model.shareAbility(ability, with: AgentChoices()) == .proven)
        #expect(fixture.countAsks(ability) == 1)
        #expect(fixture.totalAsks == 1)
        #expect(fixture.answerCount == 1)
        #expect(fixture.biometric.askCount == 1)
        #expect(fixture.model.state.usableDeviceAbilities == [ability])
    }

    @Test(arguments: AskOnSwitchFixture.withPermission, [IosAccess.denied, .restricted])
    func aRefusalSavesNothingAndDoesNotAskTheOwner(ability: IosAbility, answer: IosAccess) async throws {
        let fixture = try AskOnSwitchFixture(afterAsk: answer)
        defer { fixture.temporary.delete() }

        #expect(await fixture.model.shareAbility(ability, with: AgentChoices()) == .refusedByIos)
        #expect(fixture.countAsks(ability) == 1)
        #expect(fixture.biometric.askCount == 0)
        #expect(fixture.model.state.usableDeviceAbilities.isEmpty)
        #expect(fixture.model.refusedByIos == [ability])
        #expect(ProofMessage.find(.refusedByIos, biometry: .faceId) == nil)
    }

    @Test(arguments: [IosAccess.denied, .restricted])
    func anEarlierRefusalShowsNoPrompt(access: IosAccess) async throws {
        let fixture = try AskOnSwitchFixture(access)
        defer { fixture.temporary.delete() }

        #expect(await fixture.model.shareAbility(.camera, with: AgentChoices()) == .refusedByIos)
        #expect(fixture.totalAsks == 0)
        #expect(fixture.biometric.askCount == 0)
        #expect(fixture.model.state.usableDeviceAbilities.isEmpty)
    }

    @Test(arguments: [IosAccess.granted, .limited, .writeOnly, .notOnDevice])
    func anAbilityIosAlreadyAnsweredGoesStraightToTheOwner(access: IosAccess) async throws {
        let fixture = try AskOnSwitchFixture(access)
        defer { fixture.temporary.delete() }

        #expect(await fixture.model.shareAbility(.photos, with: AgentChoices()) == .proven)
        #expect(fixture.totalAsks == 0)
        #expect(fixture.biometric.askCount == 1)
        #expect(fixture.model.state.usableDeviceAbilities == [.photos])
    }

    @Test func selectedPhotosCountAsAllowed() async throws {
        let fixture = try AskOnSwitchFixture(afterAsk: .limited)
        defer { fixture.temporary.delete() }

        #expect(await fixture.model.shareAbility(.photos, with: AgentChoices()) == .proven)
        #expect(fixture.model.state.usableDeviceAbilities == [.photos])
    }

    @Test func aCancelledFaceCheckSavesNothing() async throws {
        let fixture = try AskOnSwitchFixture(biometric: .cancelled)
        defer { fixture.temporary.delete() }

        #expect(await fixture.model.shareAbility(.camera, with: AgentChoices()) == .notProven(.cancelled))
        #expect(fixture.countAsks(.camera) == 1)
        #expect(fixture.model.state.usableDeviceAbilities.isEmpty)
    }

    @Test func twoQuickTapsAskOnce() async throws {
        let fixture = try AskOnSwitchFixture()
        defer { fixture.temporary.delete() }
        let model = fixture.model

        var second: OwnerProof?
        fixture.beforeAccessAnswer = {
            second = await model.shareAbility(.camera, with: AgentChoices())
        }
        let first = await model.shareAbility(.camera, with: AgentChoices())

        #expect(first == .proven)
        #expect(second == .notProven(.cancelled))
        #expect(fixture.countAsks(.camera) == 1)
        #expect(fixture.biometric.askCount == 1)
    }

    @Test func iosIsAskedOnlyOnceReceptorIsActive() async throws {
        let returning = try AskOnSwitchFixture(activity: [.inactive, .inactive, .active])
        defer { returning.temporary.delete() }
        let away = try AskOnSwitchFixture(activity: [.background])
        defer { away.temporary.delete() }

        #expect(await returning.model.shareAbility(.camera, with: AgentChoices()) == .proven)
        #expect(await away.model.shareAbility(.camera, with: AgentChoices()) == .notProven(.cancelled))
        #expect(away.totalAsks == 0)
        #expect(away.model.state.usableDeviceAbilities.isEmpty)
    }

    @Test func turningAnAbilityOffAsksNothing() async throws {
        let fixture = try AskOnSwitchFixture(.denied)
        defer { fixture.temporary.delete() }
        fixture.save(OwnerFixture.buildState(device: [.camera]))

        #expect(await fixture.model.stopSharing(.camera) == .proven)
        #expect(fixture.totalAsks == 0)
        #expect(fixture.biometric.askCount == 0)
        #expect(fixture.model.state.usableDeviceAbilities.isEmpty)
    }

    @Test func everyAbilityHasAnAccessSource() {
        #expect(Set(CapabilityProviders.buildAccessSources().keys) == Set(IosAbility.allCases))
    }

    @Test func welcomeAsksInTheListsOrderAndLeavesOutARefusal() async throws {
        let fixture = try AskOnSwitchFixture(exceptions: [.calendar: FakeAccess(.notAsked, afterAsk: .denied), .files: FakeAccess(.granted)])
        defer { fixture.temporary.delete() }

        #expect(await fixture.model.finishWelcome(abilities: [.location, .calendar, .files, .contacts]) == .proven)
        #expect(fixture.askedInOrder == [.contacts, .calendar, .location])
        #expect(fixture.biometric.askCount == 1)
        #expect(fixture.model.state.hasFinishedWelcome)
        #expect(fixture.model.state.usableDeviceAbilities == [.contacts, .files, .location])
    }

    @Test func welcomeFinishesWhenIosRefusesEverything() async throws {
        let fixture = try AskOnSwitchFixture(afterAsk: .denied)
        defer { fixture.temporary.delete() }

        #expect(await fixture.model.finishWelcome(abilities: [.contacts, .camera]) == .proven)
        #expect(fixture.biometric.askCount == 0)
        #expect(fixture.model.state.hasFinishedWelcome)
        #expect(fixture.model.state.usableDeviceAbilities.isEmpty)
    }

    @Test func aCancelledFaceCheckKeepsTheWelcomeOpenAndAsksIosNothingAgain() async throws {
        let fixture = try AskOnSwitchFixture(biometric: .cancelled)
        defer { fixture.temporary.delete() }

        #expect(await fixture.model.finishWelcome(abilities: [.contacts]) == .notProven(.cancelled))
        #expect(await fixture.model.finishWelcome(abilities: [.contacts]) == .notProven(.cancelled))
        #expect(!fixture.model.state.hasFinishedWelcome)
        #expect(fixture.countAsks(.contacts) == 1)
    }
}
