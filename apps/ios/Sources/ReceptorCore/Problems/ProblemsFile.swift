public struct ProblemsFile: VersionedFileContent {
    public static let currentVersion = 1
    public static let empty = ProblemsFile(record: .empty, activityCheck: nil, usagePause: nil)

    public let record: ProblemRecord
    public let activityCheck: ActivityCheck?
    public let usagePause: UsagePause?
    public let noticesAnsweredAtMs: Int64?

    public init(record: ProblemRecord, activityCheck: ActivityCheck?, usagePause: UsagePause?, noticesAnsweredAtMs: Int64? = nil) {
        self.record = record
        self.activityCheck = activityCheck
        self.usagePause = usagePause
        self.noticesAnsweredAtMs = noticesAnsweredAtMs
    }

    public func with(record: ProblemRecord) -> ProblemsFile {
        ProblemsFile(record: record, activityCheck: activityCheck, usagePause: usagePause, noticesAnsweredAtMs: noticesAnsweredAtMs)
    }

    public func with(activityCheck: ActivityCheck) -> ProblemsFile {
        ProblemsFile(record: record, activityCheck: activityCheck, usagePause: usagePause, noticesAnsweredAtMs: noticesAnsweredAtMs)
    }

    public func with(usagePause: UsagePause) -> ProblemsFile {
        ProblemsFile(record: record, activityCheck: activityCheck, usagePause: usagePause, noticesAnsweredAtMs: noticesAnsweredAtMs)
    }

    public func with(noticesAnsweredAtMs: Int64) -> ProblemsFile {
        ProblemsFile(record: record, activityCheck: activityCheck, usagePause: usagePause, noticesAnsweredAtMs: noticesAnsweredAtMs)
    }
}
