import Foundation

public struct ConnectionHistory: Sendable {
    public static let limit = 2_000
    public static let retentionDays: Int64 = 7
    public static let lifetimeMs = retentionDays * 24 * 60 * 60 * 1_000
    public private(set) var entries: [ConnectionEvent] = []

    public init() {}

    public mutating func update(_ incoming: [ConnectionEvent], nowMs: Int64) {
        entries.append(contentsOf: incoming.suffix(Self.limit))
        entries.removeAll { !Self.keeps($0, nowMs: nowMs) }
        if entries.count > Self.limit { entries.removeFirst(entries.count - Self.limit) }
    }

    private static func keeps(_ event: ConnectionEvent, nowMs: Int64) -> Bool {
        event.atMs > nowMs - lifetimeMs && event.atMs <= nowMs
    }

    mutating func append(_ event: ConnectionEvent, nowMs: Int64) -> Bool {
        guard Self.keeps(event, nowMs: nowMs) else { return false }
        if entries.count == Self.limit {
            let trimCount = Self.limit / 20
            entries.removeFirst(trimCount)
        }
        entries.append(event)
        return true
    }

    public var nextExpiryMs: Int64? {
        entries.map(\.atMs).min().map { $0 + Self.lifetimeMs }
    }

    public static func report(_ entries: [ConnectionEvent]) throws -> Data {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        return try encoder.encode(entries)
    }
}
