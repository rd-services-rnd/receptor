import Testing
@testable import Receptor

struct SignInEndedTextTests {
    @Test func aDeclinedSignInNamesTheAppAndSaysNothingWasShared() {
        #expect(SignInEndedText.buildDeclinedTitle("Claude") == "Claude wasn’t connected")
        #expect(SignInEndedText.nothingShared == "Nothing was shared.")
    }

    @Test func aWrongNumberSaysHowToGetANewOneWhileConnecting() {
        #expect(SignInEndedText.buildMismatchLine(canTryAgain: true) == "Nothing was connected. Start again to get a new number.")
        #expect(SignInEndedText.buildMismatchLine(canTryAgain: false) == "Nothing was connected.")
    }
}
