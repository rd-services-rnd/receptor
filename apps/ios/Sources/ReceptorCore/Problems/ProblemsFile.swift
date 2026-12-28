public struct ProblemsFile: VersionedFileContent {
    public static let currentVersion = 1
    public static let empty = ProblemsFile(record: .empty, activityCheck: nil, usagePause: nil)

    public let record: ProblemRecord
    public let activityCheck: ActivityCheck?
    public let usagePause: UsagePause?

    public init(record: ProblemRecord, activityCheck: ActivityCheck?, usagePause: UsagePause?) {
        self.record = record
        self.activityCheck = activityCheck
        self.usagePause = usagePause
    }

    public func with(record: ProblemRecord) -> ProblemsFile {
        ProblemsFile(record: record, activityCheck: activityCheck, usagePause: usagePause)
    }

    public func with(activityCheck: ActivityCheck) -> ProblemsFile {
        ProblemsFile(record: record, activityCheck: activityCheck, usagePause: usagePause)
    }

    public func with(usagePause: UsagePause) -> ProblemsFile {
        ProblemsFile(record: record, activityCheck: activityCheck, usagePause: usagePause)
    }
}
