import Testing
import ReceptorCore

struct GatewayOwnerTests {
    @Test func ownerFrameCarriesTheAccount() {
        let named = GatewayInput.parse(text: #"{"t":"owner","linked":true,"account":"first@example.test"}"#, recordFailure: { _ in })
        let unnamed = GatewayInput.parse(text: #"{"t":"owner","linked":true}"#, recordFailure: { _ in })
        #expect(named != unnamed)
    }

    @Test func labelsUseSignInLimits() throws {
        let longest = String(repeating: "a", count: GatewayAccount.maxLength - 2) + "@b"
        for text in ["a@b", " first@example.test ", longest, longest + "c", "a b@c", "a@@b", ""] {
            let frame = GatewayInput.parse(text: #"{"t":"owner","linked":true,"account":"\#(text)"}"#, recordFailure: { _ in })
            if let account = GatewayAccount.find(text) {
                #expect(frame == .owner(.linked(account)))
            } else {
                #expect(frame == .owner(.invalidLabel))
            }
        }
        #expect(GatewayInput.parse(text: #"{"t":"owner","linked":true,"account":42}"#, recordFailure: { _ in }) == .owner(.invalidLabel))
        #expect(GatewayInput.parse(text: #"{"t":"owner","linked":false,"account":"a@b"}"#, recordFailure: { _ in }) == .owner(.unlinked))
    }

    @Test func ownerChangesAreScopedToOneEnrolment() throws {
        let phone = try RelayPhoneId.parse("0123456789ab")
        let other = try RelayPhoneId.parse("0123456789ac")
        let first = try #require(GatewayAccount.find("first@example.test"))
        let second = try #require(GatewayAccount.find("second@example.test"))
        let stored = LinkedAccount(phoneId: phone.value, account: first)
        func resolve(_ change: LinkedAccount.Change, _ current: LinkedAccount? = stored) -> LinkedAccount? {
            LinkedAccount.resolve(phoneId: phone.value, stored: current, change: change)
        }
        #expect(resolve(.owner(phone, .linked(nil))) == stored)
        #expect(resolve(.owner(phone, .linked(second)))?.account == second)
        #expect(resolve(.owner(other, .unlinked)) == stored)
        #expect(resolve(.owner(phone, .unlinked)) == nil)
        #expect(resolve(.owner(phone, .invalidLabel)) == nil)
        let switched = resolve(.switchIssued)
        #expect(switched == nil)
        #expect(resolve(.owner(phone, .linked(nil)), switched) == nil)
        #expect(resolve(.owner(phone, .linked(second)), switched)?.account == second)
        #expect(LinkedAccount.resolve(phoneId: other.value, stored: stored, change: .owner(other, .linked(nil))) == nil)
    }

    @Test func connectionStatusFollowsTheSocket() {
        for linked in [true, false] {
            #expect(HostedLinkState.asleep(host: "example.test", isLinked: linked).connectionStatus == .connected)
        }
        #expect(HostedLinkState.connecting.connectionStatus == .connecting)
        #expect(HostedLinkState.failed(message: "").connectionStatus == .disconnected)
        #expect(HostedLinkState.off.connectionStatus == nil)
        #expect(HostedLinkState.givenUp.connectionStatus == nil)
    }
}
