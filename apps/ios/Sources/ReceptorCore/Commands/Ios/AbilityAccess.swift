public enum AbilityAccess: String, CaseIterable, Sendable, Equatable {
    case granted = "granted"
    case limited = "limited"
    case denied = "denied"
    case notAsked = "not-asked"
    case unknown = "unknown"

    public var key: String {
        rawValue
    }

    public static func find(_ access: IosAccess) -> AbilityAccess? {
        switch access {
        case .granted: .granted
        case .limited, .writeOnly: .limited
        case .denied, .restricted: .denied
        case .notAsked: .notAsked
        case .asked: .unknown
        case .notOnDevice: nil
        }
    }
}
