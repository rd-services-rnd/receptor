@MainActor
enum ProofMessage {
    static func find(_ proof: OwnerProof, biometry: Biometry?) -> String? {
        switch proof {
        case .proven, .refusedByIos, .notProven(.cancelled), .notProven(.approved):
            return nil
        case .notProven(.unavailable(let reason)):
            return buildUnavailable(reason, biometry: biometry)
        case .notProven(.failed):
            return "That didn’t work. Nothing changed. Try again."
        }
    }

    private static func buildUnavailable(_ reason: BiometricUnavailableReason, biometry: Biometry?) -> String {
        let name = biometry?.name ?? "Face ID or Touch ID"
        switch reason {
        case .notEnrolled, .notAvailable:
            return "\(name) isn’t set up. Set it up in Settings, then try again."
        case .lockedOut:
            return "\(name) is locked. Unlock your \(DeviceWord.noun) with its passcode, then try again."
        case .passcodeNotSet:
            return "Set a passcode for this \(DeviceWord.noun) in Settings, then try again."
        }
    }
}
