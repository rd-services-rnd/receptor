import Testing
@testable import ReceptorCore

@Suite struct WelcomeChoicesTests {
    private static func build(_ abilities: Set<IosAbility>) -> WelcomeChoices {
        var choices = WelcomeChoices()
        choices.abilities = abilities
        return choices
    }

    private static func listSteps(_ choices: WelcomeChoices) -> [WelcomeStep] {
        Array(sequence(first: .abilities) { choices.findNextStep(after: $0) })
    }

    @Test func nothingIsChosenToStartWith() {
        #expect(WelcomeChoices().abilities.isEmpty)
        #expect(WelcomeChoices().healthConsent == nil)
        #expect(Self.listSteps(WelcomeChoices()) == [.abilities])
    }

    @Test func appleHealthIsExplainedAfterTheFolderAndBeforeTheReview() {
        #expect(Self.listSteps(Self.build([.contacts])) == [.abilities, .review])
        #expect(Self.listSteps(Self.build([.files])) == [.abilities, .folder, .review])
        #expect(Self.listSteps(Self.build([.health])) == [.abilities, .health, .review])
        #expect(Self.listSteps(Self.build([.files, .health])) == [.abilities, .folder, .health, .review])
    }

    @Test func theSwitchAloneIsNoAgreement() {
        #expect(Self.build([.health]).healthConsent == nil)
    }

    @Test func agreeingKeepsAppleHealthOnWithTheTimeOfTheAgreement() {
        var choices = Self.build([.contacts, .health])
        choices.agreeToHealth(atMs: 5)

        #expect(choices.abilities == [.contacts, .health])
        #expect(choices.healthConsent == HealthConsent(atMs: 5))
        #expect(choices.findNextStep(after: .health) == .review)
    }

    @Test func turningAppleHealthOffThenOnNeedsANewAgreement() {
        var choices = Self.build([.contacts, .health])
        choices.agreeToHealth(atMs: 5)
        choices.abilities.remove(.health)
        #expect(choices.abilities == [.contacts])
        #expect(choices.healthConsent == nil)
        #expect(Self.listSteps(choices) == [.abilities, .review])

        choices.abilities.insert(.health)
        #expect(choices.healthConsent == nil)
        #expect(Self.listSteps(choices) == [.abilities, .health, .review])
    }

    @Test func otherSwitchesKeepTheAgreement() {
        var choices = Self.build([.health])
        choices.agreeToHealth(atMs: 5)
        choices.abilities.insert(.camera)
        choices.abilities.remove(.camera)

        #expect(choices.healthConsent == HealthConsent(atMs: 5))
    }

    @Test func thereIsNothingToReviewOnceTheOnlyChoiceIsTurnedOff() {
        var choices = Self.build([.health])
        choices.abilities.remove(.health)

        #expect(choices.findNextStep(after: .health) == nil)
    }
}
