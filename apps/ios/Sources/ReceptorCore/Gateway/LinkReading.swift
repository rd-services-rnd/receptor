public enum LinkReading: Equatable, Sendable {
    case unknown
    case linked
    case notLinked
    case noAddress

    public static func decide(after previous: LinkReading, state: HostedLinkState, isFromRelay: Bool) -> LinkReading {
        switch state {
        case .asleep(_, isLinked: false): .notLinked
        case .asleep(_, isLinked: true): isFromRelay ? .linked : previous
        case .givenUp: .noAddress
        case .off, .connecting, .failed: previous
        }
    }
}
