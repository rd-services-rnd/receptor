import Foundation
import Testing
@testable import ReceptorCore

@Suite struct SignInConfirmationCheckTests {
    private let verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
    private let startedAtMs: Int64 = 1_000_000
    private let grant: GatewayGrant
    private let account: GatewayAccount
    private let shown: GatewaySignIn.Confirming

    init() throws {
        grant = try #require(GatewayGrant.find("user_owner1." + String(repeating: "c", count: 64)))
        account = try #require(GatewayAccount.find("owner@example.com"))
        shown = GatewaySignIn.Confirming(grant: grant, verifier: verifier, account: account, startedAtMs: startedAtMs)
    }

    private func check(
        stored: GatewaySignIn? = nil,
        nowMs: Int64? = nil,
        isPaused: Bool = false
    ) -> SignInConfirmationCheck.Verdict {
        SignInConfirmationCheck.check(
            stored: stored ?? .confirming(shown),
            shown: shown,
            nowMs: nowMs ?? startedAtMs,
            isPaused: isPaused
        )
    }

    private func refusal(_ verdict: SignInConfirmationCheck.Verdict) -> SignInConfirmationCheck.Refusal? {
        guard case .refuse(let refusal) = verdict else {
            return nil
        }
        return refusal
    }

    @Test("the confirmation the owner was shown, still within the window, grants its own grant and verifier")
    func shownConfirmationGrants() {
        #expect(check() == .grant(GatewaySignIn.Granted(grant: grant, verifier: verifier)))
        #expect(refusal(check(nowMs: startedAtMs + GatewaySignIn.signInWindowMs - 1)) == nil)
    }

    @Test("a confirmation whose sign-in started a window ago or longer is refused and its sign-in dropped")
    func expiredConfirmationIsRefusedAndDropped() throws {
        for nowMs in [startedAtMs + GatewaySignIn.signInWindowMs, startedAtMs + 10 * GatewaySignIn.signInWindowMs, startedAtMs - 1] {
            let refused = try #require(refusal(check(nowMs: nowMs)))
            #expect(refused == .windowPassed, "\(nowMs)")
            #expect(refused.dropsSignIn)
            #expect(refused.signInRefusal == .tookTooLong)
        }
    }

    @Test("a paused phone refuses, and keeps the confirmation waiting")
    func pausedPhoneRefusesAndKeeps() throws {
        let refused = try #require(refusal(check(isPaused: true)))
        #expect(refused == .paused)
        #expect(!refused.dropsSignIn)
        #expect(refused.signInRefusal == nil)
        #expect(refusal(check(nowMs: startedAtMs + GatewaySignIn.signInWindowMs, isPaused: true)) == .paused)
    }

    @Test("only the stored confirmation that was shown is granted")
    func onlyTheShownConfirmationIsGranted() throws {
        let otherGrant = try #require(GatewayGrant.find("user_owner1." + String(repeating: "d", count: 64)))
        let otherAccount = try #require(GatewayAccount.find("attacker@example.com"))
        let replaced = [
            GatewaySignIn.Confirming(grant: otherGrant, verifier: verifier, account: account, startedAtMs: startedAtMs),
            GatewaySignIn.Confirming(grant: grant, verifier: verifier, account: otherAccount, startedAtMs: startedAtMs),
            GatewaySignIn.Confirming(grant: grant, verifier: verifier, account: account, startedAtMs: startedAtMs + 1),
            GatewaySignIn.Confirming(grant: grant, verifier: "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", account: account, startedAtMs: startedAtMs),
        ]
        for stored in replaced {
            let refused = try #require(refusal(check(stored: .confirming(stored))))
            #expect(refused == .notTheOneShown, "\(stored)")
            #expect(!refused.dropsSignIn)
        }
    }

    @Test("nothing waiting, a started sign-in or a granted one refuses a confirmation that was shown")
    func otherStoredStatesRefuse() throws {
        let storedStates: [GatewaySignIn] = [
            .none,
            .started(try GatewaySignIn.start(verifier: verifier, nowMs: startedAtMs)),
            .granted(GatewaySignIn.Granted(grant: grant, verifier: verifier)),
        ]
        for stored in storedStates {
            #expect(refusal(check(stored: stored)) == .notTheOneShown, "\(stored)")
        }
    }

    @Test("each refusal has its own stable log line that names no account, grant or verifier")
    func refusalLogLinesAreDistinctAndPrivate() {
        let lines = SignInConfirmationCheck.Refusal.allCases.map(\.logEvent)
        #expect(lines.count == Set(lines).count)
        for line in lines {
            #expect(line.hasPrefix("Gateway sign-in confirmation refused: "), "\(line)")
            for secret in [account.value, grant.value, verifier] {
                #expect(!line.contains(secret), "\(line)")
            }
        }
    }
}
