import Testing
@testable import ReceptorCore

@Suite struct AbilitySelectionTests {
    private static let offered: [IosAbility] = [.contacts, .health, .files]

    @Test func everythingIsOnOnlyWhenEachOfferedAbilityIs() {
        #expect(!AbilitySelection.isEverythingOn(Self.offered, in: []))
        #expect(!AbilitySelection.isEverythingOn(Self.offered, in: [.contacts, .files]))
        #expect(AbilitySelection.isEverythingOn(Self.offered, in: [.contacts, .health, .files]))
        #expect(!AbilitySelection.isEverythingOn([], in: []))
    }

    @Test func selectingAllTurnsOnWhatIsLeft() {
        #expect(AbilitySelection.toggleAll(Self.offered, in: []) == Set(Self.offered))
        #expect(AbilitySelection.toggleAll(Self.offered, in: [.contacts]) == Set(Self.offered))
    }

    @Test func clearingAllTurnsEverythingOff() {
        #expect(AbilitySelection.toggleAll(Self.offered, in: Set(Self.offered)).isEmpty)
    }

    @Test func anAbilityThatIsNotOfferedIsNeverTurnedOn() {
        #expect(!AbilitySelection.toggleAll([.contacts], in: []).contains(.camera))
    }

    @Test func selectingAllKeepsAnAppleHealthAgreementAndClearingAllDropsIt() {
        var choices = WelcomeChoices()
        choices.agreeToHealth(atMs: 5)

        choices.abilities = AbilitySelection.toggleAll(Self.offered, in: choices.abilities)
        #expect(choices.abilities == Set(Self.offered))
        #expect(choices.healthConsent == HealthConsent(atMs: 5))

        choices.abilities = AbilitySelection.toggleAll(Self.offered, in: choices.abilities)
        #expect(choices.healthConsent == nil)

        choices.abilities = AbilitySelection.toggleAll(Self.offered, in: choices.abilities)
        #expect(choices.healthConsent == nil)
        #expect(choices.findNextStep(after: .folder) == .health)
    }
}
