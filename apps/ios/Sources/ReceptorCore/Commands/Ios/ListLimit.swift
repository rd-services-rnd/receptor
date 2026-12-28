public struct ListLimit: Sendable, Equatable {
    public let standard: Int
    public let most: Int

    static let listing = ListLimit(standard: 50, most: 1_000)
    static let contacts = ListLimit(standard: 50, most: 10_000)
    static let healthRecords = ListLimit(standard: 1_000, most: 100_000)
    static let samples = ListLimit(standard: Int.max, most: Int.max)
    static let single = ListLimit(standard: 1_000, most: 1_000)

    public static func find(_ command: IosCommand) -> ListLimit {
        switch command {
        case .contactsSearch: contacts
        case .healthRead: healthRecords
        case .sensorRead: samples
        default: command.isListing ? listing : single
        }
    }

    public func apply(_ asked: Int?) throws -> Int {
        guard let asked else {
            return standard
        }
        guard asked >= 1 else {
            throw UsageError("--limit needs a number from 1")
        }
        return min(asked, most)
    }

    public static func buildMoreNote(shown: Int) -> String {
        "Note: there are more. Use --limit for more than \(shown)."
    }
}
