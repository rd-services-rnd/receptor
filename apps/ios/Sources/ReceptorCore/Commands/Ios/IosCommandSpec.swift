import Foundation

public struct IosCommandArgument: Sendable, Equatable {
    public let label: String
    public let isRequired: Bool
    public let isRepeated: Bool

    public init(label: String, isRequired: Bool, isRepeated: Bool = false) {
        self.label = label
        self.isRequired = isRequired
        self.isRepeated = isRepeated
    }
}

extension IosCommand {
    public var summary: String {
        switch self {
        case .status: "Whether Receptor is on and whether this agent’s mode lets it ask for changes"
        case .skill: "Print a short guide to using this phone"
        case .perms: "iOS access Receptor holds for each ability, and what the owner has turned on"
        case .permsRequest: "Ask the owner to turn on up to \(PermissionRequest.mostAbilities) abilities for you"
        case .doctor: "Check what stops Receptor working on this phone, as one report you can share"
        case .auditList: "Recent audit entries, newest first"
        case .auditVerify: "Check that Activity's record hasn't been altered"
        case .contactsSearch: "Find contacts by name, number or email; every contact without a text"
        case .contactsGet: "One contact in full"
        case .contactsAdd: "Add a contact"
        case .contactsEdit: "Change a contact"
        case .contactsDelete: "Delete a contact"
        case .calendarList: "Calendars on this phone"
        case .calendarEvents: "Events between two times"
        case .calendarAdd: "Add an event"
        case .calendarEdit: "Change an event"
        case .calendarDelete: "Delete an event"
        case .remindersLists: "Reminder lists on this phone"
        case .remindersList: "Reminders in a list"
        case .remindersAdd: "Add a reminder"
        case .remindersEdit: "Change a reminder"
        case .remindersComplete: "Mark a reminder as done"
        case .remindersDelete: "Delete a reminder"
        case .notifPost: "Post a message on the owner's phone"
        case .camPhoto: "Take one visible photo as a JPEG. The owner approves a session for either camera until Done or five minutes idle"
        case .locFix: "Where the phone is now (a fresh fix)"
        case .locLast: "The last known position (instant, may be old)"
        case .photosAlbums: "Photo albums on this phone"
        case .photosSubjects: "Subjects this phone can search for in photos"
        case .photosSearch: "Find photos by subject, text, album or date"
        case .photosSheet: PhotoSearchCopy.sheetSummary
        case .photosGet: "Save one photo to a file you can view"
        case .photosSave: "Save an image or video from out/ to Photos (up to 100 MB)"
        case .filesList: "Files Receptor can reach"
        case .filesRead: "Read a file Receptor can reach"
        case .filesHash: "SHA-256 of one or more files, to check a copy"
        case .filesFetch: "Download a file from another device into out/inbox"
        case .filesShare: "Make an expiring download link for a file"
        case .filesReceive: "Make a one-time upload link. The file lands in out/inbox (or --to)"
        case .filesLinks: "List live share and upload links"
        case .filesRevoke: "End a share or upload link early"
        case .filesRequest: "Ask the owner to share a folder or file"
        case .sensorList: "Sensors on this phone"
        case .sensorRead: "Read a sensor once, or record it for a while"
        case .healthTypes: "Apple Health types Receptor can read or add"
        case .healthRead: "Apple Health records of one type"
        case .healthDaily: "Daily totals from Apple Health, without counting overlapping sources twice"
        case .healthSummary: "Averages from Apple Health for 7, 30 or 90 complete days, and the change from the days before"
        case .healthChart: "A picture of one type's days and average, for the view tool"
        case .healthWrite: "Add or update your Apple Health entries: weight, body_fat, exercise, nutrition. The owner approves every time"
        case .healthDelete: "Delete Apple Health entries you added. The owner approves every time"
        case .shortcutsList: "Shortcuts the owner has shared with Receptor"
        case .shortcutsRun: "Run one of those shortcuts"
        case .batch: "Run several commands as one job, with one request"
        }
    }

    public var details: String {
        switch self {
        case .batch: BatchText.details
        case .photosSheet: PhotoSearchCopy.sheetDetails
        case .permsRequest: "Answers at once. The owner decides on the phone. Run it again to see whether it's on."
        default: ""
        }
    }

    public var arguments: [IosCommandArgument] {
        switch self {
        case .contactsSearch: [IosCommandArgument(label: "[text]", isRequired: false, isRepeated: true)]
        case .skill: [IosCommandArgument(label: "[topic]", isRequired: false)]
        case .permsRequest: [IosCommandArgument(label: "<ability>...", isRequired: false, isRepeated: true)]
        case .contactsGet, .contactsEdit, .contactsDelete, .calendarEdit, .calendarDelete,
             .remindersEdit, .remindersComplete, .remindersDelete: [IosCommandArgument(label: "<id>", isRequired: true)]
        case .photosSheet:
            [
                IosCommandArgument(label: "<id>", isRequired: true),
                IosCommandArgument(label: "<id>...", isRequired: true, isRepeated: true),
            ]
        case .photosGet: [IosCommandArgument(label: "<id>", isRequired: true)]
        case .photosSave: [IosCommandArgument(label: "<file>", isRequired: true)]
        case .filesList: [IosCommandArgument(label: "[path]", isRequired: false)]
        case .filesRead: [IosCommandArgument(label: "<path>", isRequired: true)]
        case .filesHash: [IosCommandArgument(label: "<file>...", isRequired: true, isRepeated: true)]
        case .filesFetch: [IosCommandArgument(label: "<link>", isRequired: true)]
        case .filesShare: [IosCommandArgument(label: "<path>", isRequired: true)]
        case .filesRevoke: [IosCommandArgument(label: "<id>|all", isRequired: true)]
        case .filesRequest: [IosCommandArgument(label: "<what you need>", isRequired: true)]
        case .sensorRead: [IosCommandArgument(label: "<type>", isRequired: true)]
        case .healthRead, .healthDaily, .healthChart, .healthWrite, .healthDelete: [IosCommandArgument(label: "<type>", isRequired: true)]
        case .healthSummary: [IosCommandArgument(label: "[type]", isRequired: false)]
        case .shortcutsRun: [IosCommandArgument(label: "<name>", isRequired: true)]
        default: []
        }
    }

    public var usage: String {
        arguments.map(\.label).joined(separator: " ")
    }

    public var options: [CommandOption] {
        switch self {
        case .status:
            [CommandOption(name: "all", value: nil, help: "include every agent's mode")]
        case .permsRequest:
            [CommandOption(name: Self.reasonOption, value: "TEXT", help: "what you need it for, shown to the owner as your words")]
        case .calendarEvents:
            [
                CommandOption(name: "from", value: "WHEN", help: "start time (default now)"),
                CommandOption(name: "to", value: "WHEN", help: "end time (default a week after the start)"),
                CommandOption(name: "calendar", value: "ID", help: "only this calendar"),
            ]
        case .remindersList:
            [
                CommandOption(name: "list", value: "ID", help: "only this list (default all lists)"),
                CommandOption(name: "done", value: nil, help: "include finished reminders"),
            ]
        case .camPhoto:
            [
                CommandOption(name: CameraLens.option, value: CameraLens.choices, help: "camera to use (default back)"),
                CommandOption(name: "out", value: "PATH", help: "where to save the photo (default out/cam-<id>.jpg)"),
            ]
        case .notifPost:
            [CommandOption(name: AgentNotice.option, value: "TEXT", help: "one line of up to \(AgentNotice.maxLength) characters")]
        case .locFix:
            [
                CommandOption(name: "timeout", value: "SECONDS", help: "give up after this long (default 30)"),
                CommandOption(name: "power", value: "high|balanced|low", help: "accuracy against battery (default high)"),
            ]
        case .photosSearch:
            [
                CommandOption(name: PhotoSearchSwitch.subject.key, value: "WORD", help: "match a subject label"),
                CommandOption(name: PhotoSearchSwitch.text.key, value: "WORDS", help: "match words in text"),
                CommandOption(name: "sheet", value: "PATH", help: "save a numbered contact sheet JPEG of up to \(ContactSheetLayout.maxSheetPhotos) results"),
                CommandOption(name: "album", value: "ID", help: "only this album"),
                CommandOption(name: "until", value: "WHEN", help: "only photos taken before this time"),
            ]
        case .photosSheet:
            [CommandOption(name: "out", value: "PATH", help: "where to save it (default out/photo-sheet-<time>.jpg)")]
        case .photosGet, .filesRead:
            [CommandOption(name: "out", value: "PATH", help: "write it to this file")]
        case .sensorRead:
            [
                CommandOption(name: "duration", value: "DURATION", help: "record for this long, e.g. 10s (default: one reading)"),
                CommandOption(name: SensorRate.option, value: SensorRate.choices, help: "how often to sample (default normal, about 5 Hz)"),
                CommandOption(name: StepDays.option, value: "1-\(StepDays.mostDays)", help: "pedometer: total steps for each of the last complete days"),
                CommandOption(name: "out", value: "PATH", help: "write samples to this file"),
            ]
        case .filesFetch:
            [CommandOption(name: "to", value: "DIR", help: "folder in this agent's out/ (default out/inbox)")]
        case .filesShare:
            [
                CommandOption(name: "ttl", value: "DURATION", help: "how long the link works (default 1h, at most 7d)"),
                CommandOption(name: "device", value: "NAME", help: "only this device can fetch the file"),
                CommandOption(name: "once", value: nil, help: "the link works for one download"),
            ]
        case .filesReceive:
            [
                CommandOption(name: FilesReceiveInput.toOption, value: "DIR", help: "folder in this agent's out/ (default out/inbox)"),
                CommandOption(name: FilesShareInput.ttlOption, value: "DURATION", help: "how long the link works (default 1h, at most 7d)"),
                CommandOption(name: FilesReceiveInput.maxMegabytesOption, value: "N", help: "largest upload accepted (default 500). The Receptor address carries up to 4"),
            ]
        case .shortcutsRun:
            [CommandOption(name: "input", value: "TEXT", help: "text passed to the shortcut")]
        case .batch:
            [CommandOption(name: BatchText.keepGoingOption, value: nil, help: "carry on after a step fails")]
        case .contactsAdd, .contactsEdit, .contactsDelete, .calendarAdd, .calendarEdit, .calendarDelete,
             .remindersAdd, .remindersEdit, .remindersComplete, .remindersDelete:
            changeOptions
        case .healthTypes, .healthRead, .healthDaily, .healthSummary, .healthChart, .healthWrite, .healthDelete:
            healthOptions
        case .skill, .perms, .doctor, .auditList, .auditVerify, .contactsSearch, .contactsGet, .calendarList,
             .remindersLists, .locLast, .photosAlbums, .photosSubjects, .photosSave, .filesList, .filesHash, .filesLinks, .filesRevoke,
             .filesRequest, .sensorList, .shortcutsList:
            []
        }
    }

    public static let reasonOption = "why"

    public var allOptions: [CommandOption] {
        var all = options
        if isListing {
            all.append(CommandOption(name: "limit", value: "N", help: "show at most N items"))
            all.append(CommandOption(
                name: "since",
                value: "WHEN",
                help: "only items since a time (2026-10-14, 2h, 30m) or sequence number"
            ))
            all.append(CommandOption(name: "out", value: "PATH", help: "write the results to this file"))
        }
        if asks {
            all.append(CommandOption(name: Self.reasonOption, value: "TEXT", help: "one line shown to the owner as your reason, if they're asked"))
        }
        all.append(CommandOption(name: "fields", value: "a,b", help: "only these fields"))
        all.append(CommandOption(name: "json", value: nil, help: "JSON Lines output"))
        all.append(CommandOption(name: "help", value: nil, help: "show this help"))
        return all
    }

    public var flags: [String: Bool] {
        Dictionary(allOptions.map { ($0.name, $0.value != nil) }, uniquingKeysWith: { first, _ in first })
    }
}
