public enum PhoneAccess: Equatable, Sendable {
    case on
    case paused
    case unreachable(AddressTrouble)

    public static func decide(isPaused: Bool, trouble: AddressTrouble?) -> PhoneAccess {
        if isPaused {
            return .paused
        }
        return trouble.map(PhoneAccess.unreachable) ?? .on
    }
}
