public struct AskedCommand: Sendable, Equatable {
    public let command: IosCommand
    public let change: ChangePreview?

    public init(command: IosCommand, change: ChangePreview?) {
        self.command = command
        self.change = change
    }

    var count: Int {
        change?.count ?? 1
    }

    func isSameKind(as other: AskedCommand) -> Bool {
        command == other.command && change?.kind == other.change?.kind
    }
}

public enum BatchText {
    public static let keepGoingOption = "keep-going"
    static let details = """
        Reads the steps from stdin, one receptor command per line (without the word receptor):
          receptor batch --why "You asked me to add both" <<'EOF'
          calendar add --title "Dentist" --start 2027-01-12T09:00 --end 2027-01-12T09:30
          reminders add --title "Bring the forms" --due 2027-01-11T18:00
          EOF
        Receptor reads the whole list first. If any steps ask, the owner gets one request
        listing them; on approval the list runs in order, once. At most \(BatchInput.maxSteps) steps, \(BatchRules.maxAsking) that ask.
        It stops at the first failure unless --\(keepGoingOption), and says where. The whole call has
        \(CallDeadline.callMs / 1000) seconds, and the reply says which steps ran.
        Two steps can't change the same item, and shortcuts run can only be the last step.
        cam photo asks by itself when its turn comes.
        """
    private static let line = "\(IosCommand.linePrefix) \(IosCommand.batch.name)"

    public static func countThings(_ asked: [AskedCommand]) -> Int {
        findKind(asked) == nil ? asked.count : asked.map(\.count).reduce(0, +)
    }

    public static func buildAttempt(_ asked: [AskedCommand]) -> String {
        if let only = asked.first, asked.count == 1 {
            return CommandText.buildAttempt(only.command, change: only.change)
        }
        let count = countThings(asked)
        return findKind(asked).map { "\($0.verb) \(count) \($0.noun)" } ?? "do \(count) things"
    }

    public static func buildAuditLine(_ lines: [String]) -> String {
        ([line] + lines).joined(separator: "\n")
    }

    public static func buildDeclined(ownerName: String) -> CommandFailure {
        Reasons.fail(
            .declined,
            "\(ownerName) said no on the phone. Nothing in the batch ran.",
            hint: "Don't retry. Ask \(ownerName) what they'd like instead."
        )
    }

    public static func buildNoAnswer(ownerName: String) -> CommandFailure {
        Reasons.fail(
            .noAnswer,
            "\(ownerName) didn't answer on the phone in time. Nothing in the batch ran.",
            hint: "Tell \(ownerName) you asked, and try once more when they say they're ready."
        )
    }

    private static func findKind(_ asked: [AskedCommand]) -> (verb: String, noun: String)? {
        guard let first = asked.first, asked.allSatisfy(first.isSameKind), let noun = findManyNoun(first.command) else {
            return nil
        }
        let attempt = CommandText.buildAttempt(first.command, change: first.change)
        return attempt.split(separator: " ").first.map { (String($0), noun) }
    }

    private static func findManyNoun(_ command: IosCommand) -> String? {
        switch command {
        case .contactsGet, .contactsAdd, .contactsEdit, .contactsDelete: "contacts"
        case .calendarAdd, .calendarEdit, .calendarDelete: "events"
        case .remindersAdd, .remindersEdit, .remindersComplete, .remindersDelete: "reminders"
        case .photosGet: "photos"
        case .filesRead, .filesFetch, .filesShare: "files"
        case .notifPost: "notifications"
        case .healthWrite, .healthDelete: "Apple Health entries"
        case .status, .skill, .perms, .permsRequest, .doctor, .auditList, .auditVerify, .contactsSearch, .calendarList, .calendarEvents,
             .remindersLists, .remindersList, .locFix, .locLast, .photosAlbums, .photosSubjects, .photosSearch, .photosSheet, .photosSave, .camPhoto,
             .filesList, .filesHash, .filesReceive, .filesLinks, .filesRevoke, .filesRequest, .sensorList, .sensorRead,
             .healthTypes, .healthRead, .healthDaily, .healthSummary, .healthChart, .shortcutsList, .shortcutsRun, .batch: nil
        }
    }
}
