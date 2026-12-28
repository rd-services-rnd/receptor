import LocalAuthentication

enum BiometricUnavailableReason: Sendable, Equatable {
    case notEnrolled
    case notAvailable
    case lockedOut
    case passcodeNotSet
}

enum BiometricOutcome: Sendable, Equatable {
    case approved
    case cancelled
    case unavailable(BiometricUnavailableReason)
    case failed

    static func toOutcome(_ code: LAError.Code) -> BiometricOutcome {
        switch code {
        case .userCancel, .appCancel, .systemCancel, .userFallback:
            .cancelled
        case .biometryNotEnrolled:
            .unavailable(.notEnrolled)
        case .biometryNotAvailable:
            .unavailable(.notAvailable)
        case .biometryLockout:
            .unavailable(.lockedOut)
        case .passcodeNotSet:
            .unavailable(.passcodeNotSet)
        default:
            .failed
        }
    }
}
