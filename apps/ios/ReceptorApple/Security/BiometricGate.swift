import LocalAuthentication

protocol BiometricAsking: Sendable {
    func findBiometry() -> Biometry?
    func ask(reason: String) async -> BiometricOutcome
}

struct BiometricGate: BiometricAsking {
    private static let policy = LAPolicy.deviceOwnerAuthenticationWithBiometrics
    private static let hiddenFallbackTitle = ""

    func findBiometry() -> Biometry? {
        let context = LAContext()
        _ = context.canEvaluatePolicy(Self.policy, error: nil)
        return Biometry.find(context.biometryType)
    }

    func isReady() -> Bool {
        LAContext().canEvaluatePolicy(Self.policy, error: nil)
    }

    func ask(reason: String) async -> BiometricOutcome {
        let context = LAContext()
        context.localizedFallbackTitle = Self.hiddenFallbackTitle
        var checkError: NSError?
        guard context.canEvaluatePolicy(Self.policy, error: &checkError) else {
            AppLog.record(.biometricCheckFailed, code: checkError?.code ?? 0)
            return Self.toOutcome(checkError)
        }
        do {
            let isApproved = try await context.evaluatePolicy(Self.policy, localizedReason: reason)
            return isApproved ? .approved : .failed
        } catch {
            AppLog.record(.biometricAskFailed, code: (error as NSError).code)
            return Self.toOutcome(error as NSError)
        }
    }

    private static func toOutcome(_ error: NSError?) -> BiometricOutcome {
        guard let error, error.domain == LAError.errorDomain, let code = LAError.Code(rawValue: error.code) else {
            return .failed
        }
        return BiometricOutcome.toOutcome(code)
    }
}
