import Foundation

public final class InMemoryAuditStore: AuditStore, @unchecked Sendable {
    private let lock = NSLock()
    private var entries: [AuditEntry] = []

    public init() {}

    public func findLast() -> AuditEntry? {
        lock.withLock {
            entries.last
        }
    }

    public func findFirst() -> AuditEntry? {
        lock.withLock {
            entries.first
        }
    }

    public func append(_ entry: AuditEntry) {
        lock.withLock {
            entries.append(entry)
        }
    }

    public func listRecent(limit: Int, actor: String? = nil) -> [AuditEntry] {
        guard limit > 0 else {
            return []
        }
        return lock.withLock {
            var result: [AuditEntry] = []
            for entry in entries.reversed() {
                if actor == nil || entry.actor == actor {
                    result.append(entry)
                    if result.count == limit {
                        break
                    }
                }
            }
            return result
        }
    }

    public func listAll() -> [AuditEntry] {
        lock.withLock {
            entries
        }
    }

    func replaceEntry(at index: Int, with entry: AuditEntry) {
        lock.withLock {
            entries[index] = entry
        }
    }

    func removeEntry(at index: Int) {
        lock.withLock {
            _ = entries.remove(at: index)
        }
    }
}
