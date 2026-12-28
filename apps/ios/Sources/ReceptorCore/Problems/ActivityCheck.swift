public struct ActivityAlteration: Codable, Equatable, Sendable {
    public let firstBadSeq: Int64?

    public init(firstBadSeq: Int64?) {
        self.firstBadSeq = firstBadSeq
    }

    public var problem: OwnerProblem {
        OwnerProblem(.activityChanged, subject: firstBadSeq.map(String.init) ?? "")
    }
}

public struct ActivityCheck: Codable, Equatable, Sendable {
    public static let intervalMs: Int64 = 24 * 60 * 60 * 1000

    public let checkedAtMs: Int64
    public let alteration: ActivityAlteration?

    public init(checkedAtMs: Int64, alteration: ActivityAlteration?) {
        self.checkedAtMs = checkedAtMs
        self.alteration = alteration
    }

    public static func build(_ verification: AuditVerification, atMs: Int64) -> ActivityCheck {
        ActivityCheck(
            checkedAtMs: atMs,
            alteration: verification.isOk ? nil : ActivityAlteration(firstBadSeq: verification.firstBadSeq)
        )
    }

    public static func isDue(after last: ActivityCheck?, nowMs: Int64) -> Bool {
        guard let last else {
            return true
        }
        return nowMs - last.checkedAtMs >= intervalMs || nowMs < last.checkedAtMs
    }
}
