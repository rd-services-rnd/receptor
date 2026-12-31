import Foundation
import ReceptorCore
import Testing

struct HostedAddressProgressTests {
    private static let nowMs: Int64 = 1_800_000_000_000
    private static let verifier = String(repeating: "a", count: GatewaySignIn.verifierLength)
    private static let grant = GatewayGrant.find("g1." + String(repeating: "0", count: 64))!
    private static let account = GatewayAccount.find("owner@example.com")!
    private static let gatewayBase = "https://gateway.example"
    private static let gatewayUrl = "https://gateway.example/mcp"

    private static func confirming(receivedAtMs: Int64) -> GatewaySignIn.Confirming {
        GatewaySignIn.Confirming(grant: grant, verifier: verifier, account: account, receivedAtMs: receivedAtMs)
    }

    private static func decide(
        signIn: GatewaySignIn = .none,
        signInRefusal: SignInRefusal? = nil,
        isEnrolled: Bool = false,
        linkState: HostedLinkState = .off
    ) -> HostedAddressProgress {
        HostedAddressProgress.decide(
            signIn: signIn,
            signInRefusal: signInRefusal,
            isEnrolled: isEnrolled,
            gatewayBase: gatewayBase,
            linkState: linkState,
            nowMs: nowMs
        )
    }

    @Test func noSignInAndNoAddressOffersSignIn() {
        #expect(Self.decide() == .signedOut(refusal: nil))
    }

    @Test func aRefusedSignInSaysWhy() {
        #expect(Self.decide(signInRefusal: .unusable) == .signedOut(refusal: .unusable))
        #expect(Self.decide(signInRefusal: .tookTooLong) == .signedOut(refusal: .tookTooLong))
    }

    @Test func aStartedSignInStillOffersSignIn() {
        let started = GatewaySignIn.Started(verifier: Self.verifier, startedAtMs: Self.nowMs)
        #expect(Self.decide(signIn: .started(started)) == .signedOut(refusal: nil))
    }

    @Test func aCurrentConfirmationAsksTheOwner() {
        let confirming = Self.confirming(receivedAtMs: Self.nowMs - 1_000)
        #expect(Self.decide(signIn: .confirming(confirming)) == .confirming(confirming))
    }

    @Test func aConfirmationPastTheWindowSaysItTookTooLong() {
        let confirming = Self.confirming(receivedAtMs: Self.nowMs - GatewaySignIn.confirmWindowMs)
        #expect(Self.decide(signIn: .confirming(confirming)) == .signedOut(refusal: .tookTooLong))
    }

    @Test func aGrantWithoutAnAddressIsGettingOne() {
        let granted = GatewaySignIn.Granted(grant: Self.grant, verifier: Self.verifier)
        #expect(Self.decide(signIn: .granted(granted), linkState: .connecting) == .gettingAddress)
    }

    @Test func aGrantWhoseEnrolmentFailedShowsTheFailure() {
        let granted = GatewaySignIn.Granted(grant: Self.grant, verifier: Self.verifier)
        let progress = Self.decide(signIn: .granted(granted), linkState: .failed(message: HostedFailureText.timeout))
        #expect(progress == .failed(message: HostedFailureText.timeout))
    }

    @Test func aGrantReceptorsServersRefuseAsksForANewSignIn() {
        let granted = GatewaySignIn.Granted(grant: Self.grant, verifier: Self.verifier)
        let refused = HostedLinkState.failed(message: HostedEnrolmentReply.signInAgainText, isSignInRefused: true)
        #expect(Self.decide(signIn: .granted(granted), linkState: refused) == .signedOut(refusal: .tookTooLong))
    }

    @Test func aStoredAddressIsReadyWhileTheLinkSleeps() {
        let progress = Self.decide(isEnrolled: true, linkState: .off)
        #expect(progress == .ready(url: Self.gatewayUrl, isLinked: true, problem: nil))
    }

    @Test func anUnlinkedAddressSaysSo() {
        let progress = Self.decide(isEnrolled: true, linkState: .asleep(host: "p1.example.net", isLinked: false))
        #expect(progress == .ready(url: Self.gatewayUrl, isLinked: false, problem: nil))
    }

    @Test func aFailingLinkKeepsTheAddressAndShowsTheProblem() {
        let progress = Self.decide(isEnrolled: true, linkState: .failed(message: HostedFailureText.unreachable))
        #expect(progress == .ready(url: Self.gatewayUrl, isLinked: true, problem: HostedFailureText.unreachable))
    }

    @Test func aStoredAddressWinsOverALeftoverGrant() {
        let granted = GatewaySignIn.Granted(grant: Self.grant, verifier: Self.verifier)
        let progress = Self.decide(signIn: .granted(granted), isEnrolled: true, linkState: .connecting)
        #expect(progress == .ready(url: Self.gatewayUrl, isLinked: true, problem: nil))
    }

    @Test func aStoredAddressIsTheGatewaysNotThePhonesEnrolmentHost() {
        let progress = Self.decide(isEnrolled: true, linkState: .asleep(host: "p1.example.net", isLinked: true))
        #expect(progress == .ready(url: Self.gatewayUrl, isLinked: true, problem: nil))
    }
}
