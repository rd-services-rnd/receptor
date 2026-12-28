public enum IosAccessVerdict: Sendable, Equatable {
    case allowed
    case refused
    case notAnswered

    public static func decide(_ access: IosAccess) -> IosAccessVerdict {
        switch access {
        case .notAsked: .notAnswered
        case .denied, .restricted: .refused
        case .granted, .limited, .writeOnly, .asked, .notOnDevice: .allowed
        }
    }
}
