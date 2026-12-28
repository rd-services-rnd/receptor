import Foundation

public protocol AuditStore: Sendable {
    func findLast() -> AuditEntry?
    func findFirst() -> AuditEntry?
    func append(_ entry: AuditEntry)
    func listRecent(limit: Int, actor: String?) -> [AuditEntry]
    func listAll() -> [AuditEntry]
    func listNewestBefore(_ cursor: ActivityCursor, limit: Int) -> [AuditEntry]
}

extension AuditStore {
    public func listNewestBefore(_ cursor: ActivityCursor, limit: Int) -> [AuditEntry] {
        guard limit > 0 else {
            return []
        }
        let newestFirst = listAll().sorted { $0.seq > $1.seq }
        switch cursor {
        case .newest:
            return Array(newestFirst.prefix(limit))
        case .before(let seq):
            return Array(newestFirst.lazy.filter { $0.seq < seq }.prefix(limit))
        }
    }
}
