import Foundation

public struct OwnerAuditNote: Sendable, Equatable, Hashable {
    public let action: OwnerAuditAction
    public let detail: String
    public let outcome: String

    public init(action: OwnerAuditAction, detail: String, outcome: String = AuditLog.okOutcome) {
        self.action = action
        self.detail = detail
        self.outcome = outcome
    }
}

public struct OwnerChange: Sendable, Equatable {
    public let before: OwnerState
    public let after: OwnerState
    public let needsBiometric: Bool
    public let notes: [OwnerAuditNote]

    public init(before: OwnerState, after: OwnerState, needsBiometric: Bool, notes: [OwnerAuditNote]) {
        self.before = before
        self.after = after
        self.needsBiometric = needsBiometric
        self.notes = notes
    }

    public var isChange: Bool {
        before != after
    }

    public func listRemovedConnectionIds() -> [String] {
        before.agents.keys.filter { after.agents[$0] == nil }.sorted()
    }

    public static func none(_ state: OwnerState) -> OwnerChange {
        OwnerChange(before: state, after: state, needsBiometric: false, notes: [])
    }
}
