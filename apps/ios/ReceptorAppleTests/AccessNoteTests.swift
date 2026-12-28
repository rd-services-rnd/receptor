import ReceptorCore
import Testing
@testable import Receptor

struct AccessNoteTests {
    @Test func aLimitedChoiceInIosIsNamed() {
        #expect(AccessNote.find(.contacts, access: .limited, hasAskedBefore: false)
            == "iOS shares only the contacts you chose. Change this in Settings.")
        #expect(AccessNote.find(.photos, access: .limited, hasAskedBefore: false)
            == "iOS shares only the photos you chose. Change this in Settings.")
    }

    @Test func locationSaysIosAsksAgainOnlyWhenItHasAskedBefore() {
        #expect(AccessNote.find(.location, access: .notAsked, hasAskedBefore: true) == AccessNote.locationAsksAgain)
        #expect(AccessNote.find(.location, access: .notAsked, hasAskedBefore: false) == nil)
        #expect(AccessNote.find(.location, access: .granted, hasAskedBefore: true) == nil)
    }

    @Test(arguments: IosAbility.allCases)
    func fullAccessNeedsNoNote(ability: IosAbility) {
        #expect(AccessNote.find(ability, access: .granted, hasAskedBefore: true) == nil)
        #expect(AccessNote.find(ability, access: nil, hasAskedBefore: true) == nil)
    }
}
