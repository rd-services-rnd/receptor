import Testing
@testable import Receptor

struct ModeOptionTests {
    @Test func anAgentsPageSaysChangesAreOffUntilTheyAreAllowed() {
        #expect(ModeOption.careful.buildLine(canAskToChange: false) == "Can read shared data. Changes are off.")
        #expect(ModeOption.askMeFirst.buildLine(canAskToChange: false) == "Asks before each read. Changes are off.")
    }

    @Test func aModeOnOfferPromisesNoChangesBeforeTheyAreAllowed() {
        #expect(ModeOption.careful.buildOffer(canAskToChange: false) == "Asks before each change, once you allow changes.")
        #expect(ModeOption.askMeFirst.buildOffer(canAskToChange: false)
            == "Asks before each read, and each change once you allow changes.")
    }

    @Test func aModeSaysItAsksOnceChangesAreAllowed() {
        for line in [ModeOption.buildLine, ModeOption.buildOffer] {
            #expect(line(.careful)(true) == "Asks before each change.")
            #expect(line(.askMeFirst)(true) == "Asks before each read or change.")
        }
    }

    @Test func onlyReadOnlySaysItCannotMakeChangesBesideItsName() {
        #expect(ModeOption.allCases.map(\.summary) == ["Read only · Can’t make changes", ModeOption.careful.label, ModeOption.askMeFirst.label])
    }

    @Test(arguments: [true, false])
    func readOnlyNeverMakesChanges(canAskToChange: Bool) {
        #expect(ModeOption.readOnly.buildLine(canAskToChange: canAskToChange) == "Can read shared data. Can’t make changes.")
        #expect(ModeOption.readOnly.buildOffer(canAskToChange: canAskToChange) == "Can read shared data. Can’t make changes.")
    }
}
