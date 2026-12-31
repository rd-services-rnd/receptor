import ReceptorCore
import Testing
@testable import Receptor

@MainActor
struct AddressTextTests {
    @Test func removalAndAccountChangesNameThisDevice() {
        let model = DeviceWord.model
        #expect(AddressText.giveUp == "Remove this \(model)")
        #expect(AddressText.giveUpTitle == "Remove this \(model) from Receptor?")
        #expect(AddressText.giveUpLine == "Agents reaching it through Receptor lose access until you reconnect them.")
        #expect(AddressText.givingUp == "Removing this \(model)…")
        #expect(AddressText.giveUpFailed == "Couldn't reach Receptor's servers to remove this \(model). Try again.")
        #expect(AddressText.unknownPhone == "This \(model) isn’t set up any more. Remove it, then set it up again.")
        #expect(AddressText.notLinked == "This \(model) isn’t linked any more.")
        #expect(AddressText.confirmTitle == "Link this \(model) to this account?")
        #expect(OwnerReasons.linkAddress(to: "a@example.com") == "Link this \(model) to a@example.com.")
        #expect(AddressText.linkSteps("example.org/link") == "In a browser, sign in at example.org/link, then enter a code from here.")
        #expect(AddressText.describe(.notLinked) == AddressText.notLinked)
        #expect(AddressText.describe(.failing(message: HostedFailureText.dns)) == HostedFailureText.dns)
        #expect(AddressText.declined == "That account wasn’t linked. Sign in with a different account.")
        #expect(AddressText.transferWarning == "This \(model) moves to the new account.")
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
