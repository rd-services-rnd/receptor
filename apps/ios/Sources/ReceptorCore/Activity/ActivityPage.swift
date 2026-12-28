import Foundation

public struct ActivityPage: Sendable, Equatable {
    public static let entriesKey = "entries"
    public static let moreKey = "more"

    public let entries: [SyncedEntry]
    public let more: Bool

    public init(entries: [SyncedEntry], more: Bool) {
        self.entries = entries
        self.more = more
    }

    public static func build(
        _ request: ActivityPageRequest,
        listNewestBefore: (ActivityCursor, Int) -> [AuditEntry]
    ) -> ActivityPage {
        let shown = listNewestBefore(request.cursor, request.limit + 1).sorted { $0.seq > $1.seq }
        let page = shown.prefix(request.limit)
        return ActivityPage(entries: page.map(SyncedEntry.build), more: shown.count > request.limit)
    }

    public func toJson() -> [String: JsonValue] {
        [
            Self.entriesKey: .array(entries.map { .object($0.toJson()) }),
            Self.moreKey: .bool(more),
        ]
    }
}
