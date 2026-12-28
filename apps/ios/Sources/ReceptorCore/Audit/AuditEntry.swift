import Foundation

public struct AuditEntry: Codable, Sendable, Equatable {
    public let seq: Int64
    public let ts: Int64
    public let actor: String
    public let action: String
    public let detail: String
    public let outcome: String
    public let prev: String
    public let hash: String

    public init(
        seq: Int64,
        ts: Int64,
        actor: String,
        action: String,
        detail: String,
        outcome: String,
        prev: String,
        hash: String
    ) {
        self.seq = seq
        self.ts = ts
        self.actor = actor
        self.action = action
        self.detail = detail
        self.outcome = outcome
        self.prev = prev
        self.hash = hash
    }

    public static let genesis = String(repeating: "0", count: 64)
    public static let maxDetail = 2000

    public static func clipDetail(_ detail: String) -> String {
        let utf16 = detail.utf16
        guard utf16.count > maxDetail else {
            return detail
        }
        let end = utf16.index(utf16.startIndex, offsetBy: maxDetail)
        let prefix = String(utf16[..<end]) ?? String(decoding: utf16.prefix(maxDetail), as: UTF16.self)
        return prefix + "\u{2026}"
    }

    public static func hashOf(
        seq: Int64,
        ts: Int64,
        actor: String,
        action: String,
        detail: String,
        outcome: String,
        prev: String
    ) -> String {
        let payload = CompactJson.encodeStringArray([
            String(seq),
            String(ts),
            actor,
            action,
            detail,
            outcome,
            prev,
        ])
        return CompactJson.sha256Hex(payload)
    }
}
