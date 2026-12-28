import Foundation
import ReceptorProtocol

public final class AgentNoticeQuota: @unchecked Sendable {
    public static let windowMs: Int64 = 60_000
    public static let perPhone = 10
    public static let perAgent = 3
    static let auditEntriesRead = 1_000

    struct Post: Equatable {
        let connectionId: String
        let atMs: Int64
    }

    private let audit: AuditLog
    private let clock: any Clock
    private let lock = NSLock()
    private var posts: [Post]?

    public init(audit: AuditLog, clock: any Clock) {
        self.audit = audit
        self.clock = clock
    }

    public func requireRoom(connectionId: String) throws {
        try lock.withLock {
            try Self.requireRoom(among: listRecent(), connectionId: connectionId)
        }
    }

    public func claim(connectionId: String) throws {
        try lock.withLock {
            let recent = listRecent()
            try Self.requireRoom(among: recent, connectionId: connectionId)
            posts = recent + [Post(connectionId: connectionId, atMs: clock.nowMs())]
        }
    }

    public func giveBack(connectionId: String) {
        lock.withLock {
            guard let last = posts?.lastIndex(where: { $0.connectionId == connectionId }) else {
                return
            }
            posts?.remove(at: last)
        }
    }

    private func listRecent() -> [Post] {
        let sinceMs = clock.nowMs() - Self.windowMs
        return (posts ?? listRecorded()).filter { $0.atMs > sinceMs }
    }

    private func listRecorded() -> [Post] {
        audit.recent(limit: Self.auditEntriesRead)
            .filter { $0.action == OwnerAuditAction.notifPost.key && $0.outcome == AuditLog.okOutcome }
            .map { Post(connectionId: $0.actor, atMs: $0.ts) }
    }

    private static func requireRoom(among recent: [Post], connectionId: String) throws {
        guard recent.count < perPhone, recent.count(where: { $0.connectionId == connectionId }) < perAgent else {
            throw Reasons.fail(.busy, "Too many notifications. Try again in a minute.")
        }
    }
}
