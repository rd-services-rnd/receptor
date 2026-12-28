import Foundation

public struct AuditVerification: Sendable, Equatable {
    public let isOk: Bool
    public let entries: Int64
    public let firstBadSeq: Int64?

    public init(isOk: Bool, entries: Int64, firstBadSeq: Int64?) {
        self.isOk = isOk
        self.entries = entries
        self.firstBadSeq = firstBadSeq
    }
}

public final class AuditLog: @unchecked Sendable {
    public static let okOutcome = "ok"

    private let store: any AuditStore
    private let clock: any Clock
    private let lock = NSLock()

    public init(store: any AuditStore, clock: any Clock) {
        self.store = store
        self.clock = clock
    }

    @discardableResult
    public func record(
        actor: String,
        action: String,
        detail: String,
        outcome: String = AuditLog.okOutcome
    ) -> AuditEntry {
        lock.withLock {
            let last = store.findLast()
            let seq = (last?.seq ?? 0) + 1
            let prev = last?.hash ?? AuditEntry.genesis
            let ts = clock.nowMs()
            let clipped = AuditEntry.clipDetail(detail)
            let hash = AuditEntry.hashOf(
                seq: seq,
                ts: ts,
                actor: actor,
                action: action,
                detail: clipped,
                outcome: outcome,
                prev: prev
            )
            let entry = AuditEntry(
                seq: seq,
                ts: ts,
                actor: actor,
                action: action,
                detail: clipped,
                outcome: outcome,
                prev: prev,
                hash: hash
            )
            store.append(entry)
            return entry
        }
    }

    public func recent(limit: Int, actor: String? = nil) -> [AuditEntry] {
        store.listRecent(limit: limit, actor: actor)
    }

    public func readActivityPage(_ request: ActivityPageRequest) -> ActivityPage {
        ActivityPage.build(request) { cursor, limit in
            store.listNewestBefore(cursor, limit: limit)
        }
    }

    public func isFromGenesis() -> Bool {
        guard let first = store.findFirst() else {
            return true
        }
        return first.seq == 1 && first.prev == AuditEntry.genesis
    }

    public func verify() -> AuditVerification {
        let entries = lock.withLock { store.listAll() }
        var prev = AuditEntry.genesis
        var expectedSeq: Int64 = 1
        var count: Int64 = 0
        for entry in entries {
            count += 1
            let expectedHash = AuditEntry.hashOf(
                seq: entry.seq,
                ts: entry.ts,
                actor: entry.actor,
                action: entry.action,
                detail: entry.detail,
                outcome: entry.outcome,
                prev: entry.prev
            )
            if entry.seq != expectedSeq || entry.prev != prev || entry.hash != expectedHash {
                return AuditVerification(isOk: false, entries: count, firstBadSeq: entry.seq)
            }
            prev = entry.hash
            expectedSeq = entry.seq + 1
        }
        return AuditVerification(isOk: true, entries: count, firstBadSeq: nil)
    }
}
