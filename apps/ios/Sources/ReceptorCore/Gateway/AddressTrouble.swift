public enum AddressTrouble: Equatable, Sendable {
    case notLinked
    case failing(message: String)

    public static func find(
        progress: HostedAddressProgress,
        link: LinkReading,
        lastingFailure: String?
    ) -> AddressTrouble? {
        guard case .ready(_, let isLinked, _) = progress else {
            return nil
        }
        guard isLinked, link != .notLinked else {
            return .notLinked
        }
        return lastingFailure.map(AddressTrouble.failing(message:))
    }
}
