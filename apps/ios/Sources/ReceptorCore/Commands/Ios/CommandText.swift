public struct CommandText: Sendable, Equatable {
    public let done: String
    public let attempt: String

    public static func build(_ command: IosCommand) -> CommandText {
        switch command {
        case .status: CommandText(done: "Checked status", attempt: "check status")
        case .skill: CommandText(done: "Read the guide", attempt: "read the guide")
        case .perms: CommandText(done: "Checked its access", attempt: "check its access")
        case .permsRequest: CommandText(done: "Asked to use an ability", attempt: "ask to use an ability")
        case .doctor: CommandText(done: "Checked this phone", attempt: "check this phone")
        case .auditList: CommandText(done: "Read Activity", attempt: "read Activity")
        case .auditVerify: CommandText(done: "Checked the log", attempt: "check the log")
        case .contactsSearch: CommandText(done: "Searched contacts", attempt: "search contacts")
        case .contactsGet: CommandText(done: "Read a contact", attempt: "read a contact")
        case .contactsAdd: CommandText(done: "Added a contact", attempt: "add a contact")
        case .contactsEdit: CommandText(done: "Edited a contact", attempt: "edit a contact")
        case .contactsDelete: CommandText(done: "Deleted a contact", attempt: "delete a contact")
        case .calendarList: CommandText(done: "Listed calendars", attempt: "list calendars")
        case .calendarEvents: CommandText(done: "Read calendar events", attempt: "read calendar events")
        case .calendarAdd: CommandText(done: "Added an event", attempt: "add an event")
        case .calendarEdit: CommandText(done: "Edited an event", attempt: "edit an event")
        case .calendarDelete: CommandText(done: "Deleted an event", attempt: "delete an event")
        case .remindersLists: CommandText(done: "Listed reminder lists", attempt: "list reminder lists")
        case .remindersList: CommandText(done: "Read reminders", attempt: "read reminders")
        case .remindersAdd: CommandText(done: "Added a reminder", attempt: "add a reminder")
        case .remindersEdit: CommandText(done: "Edited a reminder", attempt: "edit a reminder")
        case .remindersComplete: CommandText(done: "Completed a reminder", attempt: "complete a reminder")
        case .remindersDelete: CommandText(done: "Deleted a reminder", attempt: "delete a reminder")
        case .camPhoto: CommandText(done: "Took a photo", attempt: CameraText.attempt)
        case .notifPost: CommandText(done: "Posted a notification", attempt: "post a notification")
        case .locFix: CommandText(done: "Read your location", attempt: "read your location")
        case .locLast: CommandText(done: "Read your last location", attempt: "read your last location")
        case .photosAlbums: CommandText(done: "Listed photo albums", attempt: "list photo albums")
        case .photosSubjects: CommandText(done: PhotoSearchCopy.activitySubjectsDone, attempt: PhotoSearchCopy.activitySubjectsAttempt)
        case .photosSheet: CommandText(done: ContactSheetLayout.describeSheet(count: nil), attempt: "make a photo contact sheet")
        case .photosSearch: CommandText(done: "Searched photos", attempt: "search photos")
        case .photosGet: CommandText(done: "Read a photo", attempt: "read a photo")
        case .photosSave: CommandText(done: "Saved to Photos", attempt: "save to Photos")
        case .filesList: CommandText(done: "Listed files", attempt: "list files")
        case .filesRead: CommandText(done: "Read a file", attempt: "read a file")
        case .filesHash: CommandText(done: "Checked a file", attempt: "check a file")
        case .filesFetch: CommandText(done: "Received a file", attempt: "receive a file")
        case .filesShare: CommandText(done: "Made a link to a file", attempt: "send a file")
        case .filesReceive: CommandText(done: "Made an upload link", attempt: "make an upload link")
        case .filesLinks: CommandText(done: "Listed its links", attempt: "list its links")
        case .filesRevoke: CommandText(done: "Ended a link", attempt: "end a link")
        case .filesRequest: CommandText(done: "Asked for a folder or file", attempt: "ask for a folder or file")
        case .sensorList: CommandText(done: "Listed sensors", attempt: "list sensors")
        case .sensorRead: CommandText(done: "Read motion data", attempt: "read motion data")
        case .healthTypes: CommandText(done: "Listed Apple Health types", attempt: "list Apple Health types")
        case .healthRead: CommandText(done: "Read Apple Health", attempt: "read Apple Health")
        case .healthDaily: CommandText(done: "Read Apple Health daily totals", attempt: "read Apple Health daily totals")
        case .healthSummary: CommandText(done: "Read an Apple Health summary", attempt: "read an Apple Health summary")
        case .healthChart: CommandText(done: "Made an Apple Health chart", attempt: "make an Apple Health chart")
        case .healthWrite: CommandText(done: "Added to Apple Health", attempt: "add to Apple Health")
        case .healthDelete: CommandText(done: "Deleted from Apple Health", attempt: "delete from Apple Health")
        case .shortcutsList: CommandText(done: "Listed shortcuts", attempt: "list shortcuts")
        case .shortcutsRun: CommandText(done: "Ran a shortcut", attempt: "run a shortcut")
        case .batch: CommandText(done: "Ran several commands", attempt: "run several commands")
        }
    }

    public static func buildAttempt(_ command: IosCommand, change: ChangePreview?) -> String {
        guard command.ability == .health, let change else {
            return build(command).attempt
        }
        let verb = switch change.kind {
        case .add: "add"
        case .edit: "change"
        case .delete: "delete"
        }
        return change.count == 1 ? "\(verb) an Apple Health entry" : "\(verb) \(change.count) Apple Health entries"
    }

    public static func buildTitle(_ asked: AskedCommand) -> String {
        let attempt = buildAttempt(asked.command, change: asked.change)
        return attempt.prefix(1).uppercased() + attempt.dropFirst()
    }

    public static func findCommand(line: String) -> IosCommand? {
        IosCommand.find(line: line)
    }
}
