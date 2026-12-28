import Foundation

public enum SignInConfirmationCheck {
    public enum Verdict: Sendable, Equatable {
        case grant(GatewaySignIn.Granted)
        case refuse(Refusal)
    }

    public enum Refusal: String, Sendable, Equatable, CaseIterable {
        case paused = "Gateway sign-in confirmation refused: Receptor is paused"
        case notTheOneShown = "Gateway sign-in confirmation refused: the waiting confirmation is not the one shown"
        case windowPassed = "Gateway sign-in confirmation refused: the sign-in window has passed"

        public var logEvent: String {
            rawValue
        }

        public var signInRefusal: SignInRefusal? {
            switch self {
            case .paused, .notTheOneShown:
                nil
            case .windowPassed:
                .tookTooLong
            }
        }

        public var dropsSignIn: Bool {
            switch self {
            case .paused, .notTheOneShown:
                false
            case .windowPassed:
                true
            }
        }
    }

    public static func check(
        stored: GatewaySignIn,
        shown: GatewaySignIn.Confirming,
        nowMs: Int64,
        isPaused: Bool
    ) -> Verdict {
        if isPaused {
            return .refuse(.paused)
        }
        if stored != .confirming(shown) {
            return .refuse(.notTheOneShown)
        }
        if !shown.isCurrent(at: nowMs) {
            return .refuse(.windowPassed)
        }
        return .grant(shown.toGranted())
    }
}
