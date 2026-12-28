import Foundation

public struct AgentPlan: Sendable, Equatable, Hashable {
    public let before: AgentRecord
    public let after: AgentRecord
    public let needsFingerprint: Bool

    public init(before: AgentRecord, after: AgentRecord, needsFingerprint: Bool) {
        self.before = before
        self.after = after
        self.needsFingerprint = needsFingerprint
    }

    public var isChange: Bool {
        after != before
    }

    public var stopsCode: Bool {
        before.settings.code.runsCode && !after.settings.code.runsCode
    }

    public static func build(before: AgentRecord, after: AgentRecord) -> AgentPlan {
        AgentPlan(
            before: before,
            after: after,
            needsFingerprint: after.settings.isWiderSomewhere(than: before.settings)
        )
    }
}
