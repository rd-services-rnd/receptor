import Foundation

extension IosCommand {
    private static let contactNames = [
        CommandOption(name: "given", value: "NAME", help: "first name"),
        CommandOption(name: "family", value: "NAME", help: "last name"),
        CommandOption(name: "nickname", value: "NAME", help: "nickname"),
        CommandOption(name: "org", value: "NAME", help: "company"),
        CommandOption(name: "job", value: "TITLE", help: "job title"),
    ]
    private static let eventTimes = [
        CommandOption(name: "start", value: "TIME", help: "start, e.g. 2026-10-14T09:30 (a date with --all-day)"),
        CommandOption(name: "end", value: "TIME", help: "end (the last day with --all-day)"),
        CommandOption(name: "all-day", value: nil, help: "the event lasts whole days"),
        CommandOption(name: "tz", value: "ZONE", help: "time zone, e.g. Australia/Melbourne (default the phone's)"),
    ]
    private static let eventDetails = [
        CommandOption(name: "location", value: "TEXT", help: "place"),
        CommandOption(name: "url", value: "URL", help: "web link"),
        CommandOption(name: "notes", value: "TEXT", help: "notes"),
    ]
    private static let eventScope = [
        CommandOption(name: "occurrence", value: "TIME", help: "only the event with this occurrence time in calendar events"),
        CommandOption(name: "series", value: nil, help: "every event in the series, past ones too"),
    ]
    private static let reminderDetails = [
        CommandOption(name: "due", value: "TIME", help: "due date, or date and time"),
        CommandOption(name: "priority", value: ReminderPriority.choices, help: "priority"),
        CommandOption(name: "notes", value: "TEXT", help: "notes"),
    ]
    private static let title = CommandOption(name: "title", value: "TEXT", help: "title")
    private static let clearHint = " (\"\" clears it)"

    var changeOptions: [CommandOption] {
        switch self {
        case .contactsAdd:
            Self.contactNames + [
                CommandOption(name: "phone", value: "[LABEL:]NUMBER", help: "phone number, e.g. mobile:0491570006 (repeat for more)"),
                CommandOption(name: "email", value: "[LABEL:]ADDRESS", help: "email address, e.g. work:sam@example.com (repeat for more)"),
            ]
        case .contactsEdit:
            Self.listClearable(Self.contactNames) + [
                CommandOption(name: "add-phone", value: "[LABEL:]NUMBER", help: "phone number to add (repeat for more)"),
                CommandOption(name: "remove-phone", value: "NUMBER", help: "phone number to remove, as contacts search shows it"),
                CommandOption(name: "add-email", value: "[LABEL:]ADDRESS", help: "email address to add (repeat for more)"),
                CommandOption(name: "remove-email", value: "ADDRESS", help: "email address to remove, as contacts search shows it"),
            ]
        case .calendarAdd:
            [Self.title] + Self.eventTimes + [
                CommandOption(name: "calendar", value: "ID", help: "calendar to add it to (default the phone's)"),
            ] + Self.eventDetails
        case .calendarEdit:
            [Self.title] + Self.eventTimes + Self.listClearable(Self.eventDetails) + Self.eventScope
        case .calendarDelete:
            Self.eventScope
        case .remindersAdd:
            [Self.title, CommandOption(name: "list", value: "ID", help: "list to add it to (default the phone's)")]
                + Self.reminderDetails
        case .remindersEdit:
            [Self.title] + Self.reminderDetails.map { $0.name == "priority" ? $0 : Self.toClearable($0) }
        default:
            []
        }
    }

    private static func listClearable(_ options: [CommandOption]) -> [CommandOption] {
        options.map(toClearable)
    }

    private static func toClearable(_ option: CommandOption) -> CommandOption {
        CommandOption(name: option.name, value: option.value, help: option.help + clearHint)
    }
}
