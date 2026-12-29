import ReceptorCore
import Testing
@testable import Receptor

@MainActor
struct AddressTextTests {
    @Test func removalAndAccountChangesNameThisDevice() {
        let noun = DeviceWord.noun
        #expect(AddressText.giveUp == "Remove this \(noun)")
        #expect(AddressText.giveUpTitle == "Remove this \(noun) from Receptor?")
        #expect(AddressText.giveUpLine == "Agents reaching it through Receptor lose access until you reconnect them.")
        #expect(AddressText.givingUp == "Removing this \(noun)…")
        #expect(AddressText.giveUpFailed == "Couldn't reach Receptor's servers to remove this \(noun). Try again.")
        #expect(AddressText.unknownPhone == "This \(noun) isn’t set up any more. Remove it, then set it up again.")
        #expect(AddressText.notLinked == "This \(noun) isn’t linked any more.")
        #expect(AddressText.linkSteps("example.org/link") == "In a browser, sign in at example.org/link, then enter a code from here.")
        #expect(AddressText.describe(.notLinked) == AddressText.notLinked)
        #expect(AddressText.describe(.failing(message: HostedFailureText.dns)) == HostedFailureText.dns)
        #expect(AddressText.declined == "That account wasn’t linked. Sign in with a different account.")
        #expect(AddressText.transferWarning == "This \(noun) moves to the new account.")
    }

    @Test func aSignInPastItsWindowSaysItTookTooLong() {
        #expect(AddressText.signInRefused(EnrolLinkCheck.Refusal.noSignInWithinWindow.signInRefusal) == "That sign-in took too long. Sign in again.")
    }

    @Test func everyOtherRefusalKeepsTheGeneralMessage() {
        for refusal in EnrolLinkCheck.Refusal.allCases where refusal != .noSignInWithinWindow {
            #expect(AddressText.signInRefused(refusal.signInRefusal) == "That sign-in couldn’t be used. Sign in again.", "\(refusal)")
        }
    }
}
