import LocalAuthentication
import Testing
@testable import Receptor

struct BiometricOutcomeTests {
    @Test(arguments: [
        (LAError.Code.userCancel, BiometricOutcome.cancelled),
        (.appCancel, .cancelled),
        (.systemCancel, .cancelled),
        (.userFallback, .cancelled),
        (.biometryNotEnrolled, .unavailable(.notEnrolled)),
        (.biometryNotAvailable, .unavailable(.notAvailable)),
        (.biometryLockout, .unavailable(.lockedOut)),
        (.passcodeNotSet, .unavailable(.passcodeNotSet)),
        (.authenticationFailed, .failed),
    ])
    func errorCodesMap(code: LAError.Code, expected: BiometricOutcome) {
        #expect(BiometricOutcome.toOutcome(code) == expected)
    }

    @Test func biometryNamesAndSymbols() {
        #expect(Biometry.allCases.map(\.name) == ["Face ID", "Touch ID", "Optic ID"])
        #expect(Biometry.allCases.map(\.symbolName) == ["faceid", "touchid", "opticid"])
        #expect(Biometry.find(.none) == nil)
        #expect(Biometry.find(.faceID) == .faceId)
    }
}
