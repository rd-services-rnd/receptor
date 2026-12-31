#if canImport(CryptoKit)
import CryptoKit
#else
import Crypto
#endif
import Foundation
import Testing
@testable import ReceptorCore

@Suite struct EnrolLinkCheckTests {
    private let relay = P256.Signing.PrivateKey()
    private let verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
    private let otherVerifier = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"
    private let startedAtMs: Int64 = 1_000_000
    private let key: RelayNarrowKey
    private let grant: GatewayGrant
    private let otherGrant: GatewayGrant
    private let account: GatewayAccount
    private let otherAccount: GatewayAccount
    private let started: GatewaySignIn.Started

    init() throws {
        let vector = try RelayEnrolTestVector.load()
        key = .builtIn(relay.publicKey)
        grant = try #require(GatewayGrant.find(vector.grant))
        otherGrant = try #require(GatewayGrant.find("user_owner1." + String(repeating: "d", count: 64)))
        account = try #require(GatewayAccount.find(vector.account))
        otherAccount = try #require(GatewayAccount.find("attacker@example.com"))
        started = try GatewaySignIn.start(verifier: verifier, nowMs: startedAtMs)
    }

    private func signed(
        by pair: P256.Signing.PrivateKey? = nil,
        verifier: String? = nil,
        grant: GatewayGrant? = nil,
        account: GatewayAccount? = nil
    ) throws -> Data {
        try P256TestSigner.signEnrol(
            pair ?? relay,
            challenge: GatewaySignIn.buildChallenge(verifier: verifier ?? self.verifier),
            grant: grant ?? self.grant,
            account: account ?? self.account
        )
    }

    private func link(_ signature: Data, grant: GatewayGrant? = nil, account: GatewayAccount? = nil) -> GatewayEnrolLink {
        GatewayEnrolLink(grant: grant ?? self.grant, account: account ?? self.account, signature: signature)
    }

    private func check(
        _ link: GatewayEnrolLink,
        signIn: GatewaySignIn? = nil,
        nowMs: Int64? = nil,
        key: RelayNarrowKey? = nil
    ) -> EnrolLinkCheck.Verdict {
        EnrolLinkCheck.check(
            signIn: signIn ?? .started(started),
            link: link,
            nowMs: nowMs ?? startedAtMs,
            key: key ?? self.key
        )
    }

    private func confirming(_ verdict: EnrolLinkCheck.Verdict) -> GatewaySignIn.Confirming? {
        guard case .confirm(let confirming) = verdict else {
            return nil
        }
        return confirming
    }

    @Test("a link the relay signed for this phone's own challenge asks the owner to confirm the account")
    func ownChallengeAsksToConfirm() throws {
        let expected = GatewaySignIn.Confirming(grant: grant, verifier: verifier, account: account, receivedAtMs: startedAtMs)
        #expect(check(link(try signed())) == .confirm(expected))
    }

    @Test("the confirmation keeps the sign-in's verifier, never one from the link")
    func confirmationKeepsTheSignInVerifier() throws {
        let waiting = try #require(confirming(check(link(try signed()))))
        #expect(waiting.verifier == verifier)
        #expect(waiting.toGranted() == GatewaySignIn.Granted(grant: grant, verifier: verifier))
    }

    @Test("only a sign-in started within the window is checked")
    func onlyASignInWithinTheWindowIsChecked() throws {
        let candidate = link(try signed())
        #expect(confirming(check(candidate, nowMs: startedAtMs + GatewaySignIn.signInWindowMs - 1)) != nil)
        for nowMs in [startedAtMs + GatewaySignIn.signInWindowMs, startedAtMs - 1] {
            #expect(check(candidate, nowMs: nowMs) == .refuse(.noSignInWithinWindow), "\(nowMs)")
        }
    }

    @Test("only a sign-in past its window is shown as taking too long")
    func onlyASignInPastItsWindowTookTooLong() {
        for refusal in EnrolLinkCheck.Refusal.allCases {
            let expected: SignInRefusal = refusal == .noSignInWithinWindow ? .tookTooLong : .unusable
            #expect(refusal.signInRefusal == expected, "\(refusal)")
        }
    }

    @Test("the owner has ten minutes from when the link reaches the phone, however long signing in took")
    func confirmationCountsFromTheLinksArrival() throws {
        let arrivedAtMs = startedAtMs + 11 * 60_000
        let waiting = try #require(confirming(check(link(try signed()), nowMs: arrivedAtMs)))
        #expect(waiting.receivedAtMs == arrivedAtMs)
        #expect(waiting.isCurrent(at: arrivedAtMs + 10 * 60_000 - 1))
        #expect(!waiting.isCurrent(at: arrivedAtMs + 10 * 60_000))
    }

    @Test("no sign-in or one already granted refuses the link as no sign-in started")
    func noSignInOrGrantedRefuses() throws {
        let candidate = link(try signed())
        let signIns: [GatewaySignIn] = [.none, .granted(GatewaySignIn.Granted(grant: grant, verifier: verifier))]
        for signIn in signIns {
            #expect(check(candidate, signIn: signIn) == .refuse(.noSignInWithinWindow), "\(signIn)")
        }
    }

    @Test("a link that arrives while a confirmation is waiting is refused as such, and an expired confirmation is no sign-in")
    func waitingConfirmationRefusesAnotherLink() throws {
        let candidate = link(try signed())
        let waiting = GatewaySignIn.confirming(
            GatewaySignIn.Confirming(grant: grant, verifier: verifier, account: account, receivedAtMs: startedAtMs)
        )
        #expect(check(candidate, signIn: waiting) == .refuse(.confirmationAlreadyWaiting))
        #expect(check(candidate, signIn: waiting, nowMs: startedAtMs + GatewaySignIn.confirmWindowMs - 1) == .refuse(.confirmationAlreadyWaiting))
        #expect(check(candidate, signIn: waiting, nowMs: startedAtMs + GatewaySignIn.confirmWindowMs) == .refuse(.noSignInWithinWindow))
    }

    @Test("a signature made for another account, grant or challenge is refused")
    func movedSignatureIsRefused() throws {
        let moved = [
            link(try signed(account: otherAccount)),
            link(try signed(grant: otherGrant)),
            link(try signed(verifier: otherVerifier)),
            link(try signed(), account: otherAccount),
            link(try signed(), grant: otherGrant),
        ]
        for candidate in moved {
            #expect(check(candidate) == .refuse(.badSignature))
        }
    }

    @Test("a signature made for the account's other sign-in cannot be replayed on this one")
    func otherSignInSignatureCannotBeReplayed() throws {
        let forOtherSignIn = link(try signed(verifier: otherVerifier))
        #expect(check(forOtherSignIn) == .refuse(.badSignature))
        let otherStarted = try GatewaySignIn.start(verifier: otherVerifier, nowMs: startedAtMs)
        #expect(confirming(check(forOtherSignIn, signIn: .started(otherStarted))) != nil)
    }

    @Test("a signature from another key, a damaged one, a zero one or a high-S one is refused")
    func badSignaturesAreRefused() throws {
        let good = try signed()
        var damaged = good
        damaged[damaged.startIndex] ^= 1
        let others = [
            try signed(by: P256.Signing.PrivateKey()),
            damaged,
            Data(count: P256Primitives.rawSignatureBytes),
            P256TestSigner.toHighS(good),
            good.prefix(P256Primitives.rawSignatureBytes - 1),
            good + Data([0]),
        ]
        for signature in others {
            #expect(check(link(signature)) == .refuse(.badSignature))
        }
    }

    @Test("with no key built in, or one that can't be read, nothing is confirmed")
    func noUsableKeyConfirmsNothing() throws {
        let candidate = link(try signed())
        #expect(check(candidate, key: RelayNarrowKey.parse("")) == .refuse(.noKeyBuiltIn))
        #expect(check(candidate, key: .unreadable) == .refuse(.keyUnreadable))
        #expect(check(candidate, key: .noVerifier) == .refuse(.noVerifier))
    }

    @Test("each refusal has its own stable log line that names no account, grant or verifier")
    func refusalLogLinesAreDistinctAndPrivate() {
        let lines = EnrolLinkCheck.Refusal.allCases.map(\.logEvent)
        #expect(lines.count == Set(lines).count)
        for line in lines {
            #expect(line.hasPrefix("Gateway sign-in link refused: "), "\(line)")
            for secret in [account.value, grant.value, verifier] {
                #expect(!line.contains(secret), "\(line)")
            }
        }
    }
}
