import Foundation

public struct ConnectionHistory: Sendable {
    public static let limit = 2_000
    public static let retentionDays: Int64 = 7
    public static let lifetimeMs = retentionDays * 24 * 60 * 60 * 1_000
    public private(set) var rows: [HistoryRow] = []
    private var nextId = 0

    public init() {}

    public var entries: [ConnectionEvent] {
        rows.map(\.event)
    }

    public mutating func update(_ incoming: [ConnectionEvent], nowMs: Int64) {
        for event in incoming.suffix(Self.limit) { add(event) }
        rows.removeAll { !Self.keeps($0.event, nowMs: nowMs) }
        if rows.count > Self.limit { rows.removeFirst(rows.count - Self.limit) }
    }

    mutating func clear() {
        rows = []
    }

    private mutating func add(_ event: ConnectionEvent) {
        rows.append(HistoryRow(id: nextId, event: event))
        nextId += 1
    }

    private static func keeps(_ event: ConnectionEvent, nowMs: Int64) -> Bool {
        event.atMs > nowMs - lifetimeMs && event.atMs <= nowMs
    }

    mutating func append(_ event: ConnectionEvent, nowMs: Int64) -> Bool {
        guard Self.keeps(event, nowMs: nowMs) else { return false }
        if rows.count == Self.limit {
            let trimCount = Self.limit / 20
            rows.removeFirst(trimCount)
        }
        add(event)
        return true
    }

    public var nextExpiryMs: Int64? {
        rows.map(\.event.atMs).min().map { $0 + Self.lifetimeMs }
    }

    public static func report(_ entries: [ConnectionEvent]) throws -> Data {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        return try encoder.encode(entries)
    }
}
