import Foundation

public enum EnrolLinkCheck {
    public enum Verdict: Sendable, Equatable {
        case confirm(GatewaySignIn.Confirming)
        case refuse(Refusal)
    }

    public enum Refusal: String, Sendable, Equatable, CaseIterable {
        case noSignInWithinWindow = "Gateway sign-in link refused: no sign-in started within the window"
        case confirmationAlreadyWaiting = "Gateway sign-in link refused: a confirmation is already waiting"
        case noKeyBuiltIn = "Gateway sign-in link refused: no relay key built in"
        case keyUnreadable = "Gateway sign-in link refused: built-in relay key unreadable"
        case noVerifier = "Gateway sign-in link refused: no P-256 verifier on this phone"
        case badSignature = "Gateway sign-in link refused: signature does not verify"

        public var logEvent: String {
            rawValue
        }

        public var signInRefusal: SignInRefusal {
            switch self {
            case .noSignInWithinWindow:
                .tookTooLong
            case .confirmationAlreadyWaiting, .noKeyBuiltIn, .keyUnreadable, .noVerifier, .badSignature:
                .unusable
            }
        }
    }

    public static func check(
        signIn: GatewaySignIn,
        link: GatewayEnrolLink,
        nowMs: Int64,
        key: RelayNarrowKey
    ) -> Verdict {
        if case .confirming(let waiting) = signIn, waiting.isCurrent(at: nowMs) {
            return .refuse(.confirmationAlreadyWaiting)
        }
        guard case .started(let started) = signIn, started.isCurrent(at: nowMs) else {
            return .refuse(.noSignInWithinWindow)
        }
        switch key {
        case .notBuiltIn:
            return .refuse(.noKeyBuiltIn)
        case .unreadable:
            return .refuse(.keyUnreadable)
        case .noVerifier:
            return .refuse(.noVerifier)
        case .builtIn:
            break
        }
        let statement = EnrolStatement.build(
            challenge: GatewaySignIn.buildChallenge(verifier: started.verifier),
            grant: link.grant,
            account: link.account
        )
        guard key.isSignedBy(statement: statement, signature: link.signature) else {
            return .refuse(.badSignature)
        }
        return .confirm(
            GatewaySignIn.Confirming(
                grant: link.grant,
                verifier: started.verifier,
                account: link.account,
                startedAtMs: started.startedAtMs
            )
        )
    }
}
