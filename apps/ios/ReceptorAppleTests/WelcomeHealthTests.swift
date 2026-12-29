import ReceptorCore
import Testing
@testable import Receptor

@MainActor
struct WelcomeHealthTests {
    private static let consent = HealthConsent(atMs: 5)

    @Test func oneFaceCheckSavesTheAgreementWithEveryAbility() async throws {
        let fixture = try AskOnSwitchFixture()
        defer { fixture.temporary.delete() }

        #expect(await fixture.model.finishWelcome(abilities: [.contacts, .health], healthConsent: Self.consent) == .proven)
        #expect(fixture.biometric.askCount == 1)
        #expect(fixture.model.state.hasFinishedWelcome)
        #expect(fixture.model.state.healthConsent == Self.consent)
        #expect(fixture.model.state.usableDeviceAbilities == [.contacts, .health])
    }

    @Test func iosIsAskedAboutAppleHealthLastAndOnce() async throws {
        let fixture = try AskOnSwitchFixture()
        defer { fixture.temporary.delete() }
        let round = fixture.buildRound()

        #expect(await fixture.model.finishWelcome(abilities: [.health, .location, .contacts], healthConsent: Self.consent) == .proven)
        #expect(fixture.askedInOrder == [.contacts, .location])

        await round.run()
        await round.run()

        #expect(fixture.askedInOrder == [.contacts, .location, .health])
        #expect(fixture.countAsks(.health) == 1)
        #expect(fixture.totalAsks == 3)
    }

    @Test func iosIsNotAskedAboutAppleHealthWhileTheWelcomeStillCoversTheScreen() async throws {
        let fixture = try AskOnSwitchFixture()
        defer { fixture.temporary.delete() }
        let round = fixture.buildRound()
        fixture.isScreenBusy = true
        _ = await fixture.model.finishWelcome(abilities: [.health], healthConsent: Self.consent)

        await round.run()
        #expect(fixture.countAsks(.health) == 0)

        fixture.isScreenBusy = false
        await round.run()
        #expect(fixture.countAsks(.health) == 1)
    }

    @Test func withoutTheAgreementAppleHealthStaysOff() async throws {
        let fixture = try AskOnSwitchFixture()
        defer { fixture.temporary.delete() }

        #expect(await fixture.model.finishWelcome(abilities: [.contacts, .health]) == .proven)
        await fixture.buildRound().run()

        #expect(!fixture.model.state.hasHealthConsent)
        #expect(fixture.model.state.usableDeviceAbilities == [.contacts])
        #expect(fixture.countAsks(.health) == 0)
    }

    @Test(arguments: [BiometricOutcome.cancelled, .failed])
    func aFaceCheckThatDoesNotPassTurnsNothingOn(outcome: BiometricOutcome) async throws {
        let fixture = try AskOnSwitchFixture(biometric: outcome)
        defer { fixture.temporary.delete() }

        let proof = await fixture.model.finishWelcome(abilities: [.contacts, .health], healthConsent: Self.consent)
        await fixture.buildRound().run()

        #expect(proof == .notProven(outcome))
        #expect(!fixture.model.state.hasFinishedWelcome)
        #expect(fixture.model.state.usableDeviceAbilities.isEmpty)
        #expect(fixture.model.state.healthConsent == nil)
        #expect(fixture.countAsks(.health) == 0)
    }

    @Test func appleHealthIsSharedWhenIosRefusesTheRest() async throws {
        let fixture = try AskOnSwitchFixture(afterAsk: .denied)
        defer { fixture.temporary.delete() }

        #expect(await fixture.model.finishWelcome(abilities: [.camera, .health], healthConsent: Self.consent) == .proven)
        #expect(fixture.biometric.askCount == 1)
        #expect(fixture.model.state.usableDeviceAbilities == [.health])
    }
}
