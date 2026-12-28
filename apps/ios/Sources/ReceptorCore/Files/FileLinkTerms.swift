public struct FileLinkTerms: Sendable, Equatable {
    public static let anyoneNote = "Anyone with the link can download it."
    private static let units: [(name: String, ms: Int64)] = [
        ("day", 86_400_000), ("hour", 3_600_000), ("minute", 60_000), ("second", 1000),
    ]

    public let ttlMs: Int64
    public let isOnce: Bool
    public let isForOneDevice: Bool

    public init(ttlMs: Int64, isOnce: Bool, isForOneDevice: Bool) {
        self.ttlMs = ttlMs
        self.isOnce = isOnce
        self.isForOneDevice = isForOneDevice
    }

    public var worksFor: String {
        isOnce ? "\(Self.buildDuration(ttlMs)), one download" : Self.buildDuration(ttlMs)
    }

    public var accessNote: String? {
        isForOneDevice ? nil : Self.anyoneNote
    }

    private static func buildDuration(_ ms: Int64) -> String {
        var rest = ms
        var parts: [String] = []
        for unit in units where rest >= unit.ms {
            let count = rest / unit.ms
            rest %= unit.ms
            parts.append("\(count) \(unit.name)\(count == 1 ? "" : "s")")
        }
        return parts.isEmpty ? "0 seconds" : parts.joined(separator: " ")
    }
}
