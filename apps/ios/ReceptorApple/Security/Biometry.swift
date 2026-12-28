import LocalAuthentication

enum Biometry: Sendable, Equatable, CaseIterable {
    case faceId
    case touchId
    case opticId

    var name: String {
        switch self {
        case .faceId: "Face ID"
        case .touchId: "Touch ID"
        case .opticId: "Optic ID"
        }
    }

    var symbolName: String {
        switch self {
        case .faceId: "faceid"
        case .touchId: "touchid"
        case .opticId: "opticid"
        }
    }

    static func find(_ type: LABiometryType) -> Biometry? {
        switch type {
        case .faceID: .faceId
        case .touchID: .touchId
        case .opticID: .opticId
        default: nil
        }
    }
}
