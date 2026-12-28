import Foundation

public struct CalendarInfo: Sendable, Equatable {
    public let id: String
    public let title: String
    public let source: String
    public let isWritable: Bool

    public init(id: String, title: String, source: String, isWritable: Bool) {
        self.id = id
        self.title = title
        self.source = source
        self.isWritable = isWritable
    }
}

public struct RepeatRule: Sendable, Equatable {
    public enum Unit: String, Sendable, Equatable {
        case day = "day"
        case week = "week"
        case month = "month"
        case year = "year"
    }

    public let unit: Unit
    public let interval: Int
    public let rule: String

    public init(unit: Unit, interval: Int, rule: String) {
        self.unit = unit
        self.interval = interval
        self.rule = rule
    }

    var text: String {
        interval <= 1 ? "Every \(unit.rawValue)" : "Every \(interval) \(unit.rawValue)s"
    }
}

public struct CalendarEvent: Sendable, Equatable {
    public let id: String
    public let calendar: CalendarInfo
    public let title: String
    public let timing: EventTiming
    public let location: String?
    public let notes: String?
    public let url: String?
    public let repeats: RepeatRule?
    public let occurrenceMs: Int64?
    public let isDetached: Bool
    public let guestCount: Int
    public let modifiedMs: Int64?

    public init(
        id: String,
        calendar: CalendarInfo,
        title: String,
        timing: EventTiming,
        location: String?,
        notes: String?,
        url: String?,
        repeats: RepeatRule?,
        occurrenceMs: Int64?,
        isDetached: Bool,
        guestCount: Int,
        modifiedMs: Int64?
    ) {
        self.id = id
        self.calendar = calendar
        self.title = title
        self.timing = timing
        self.location = location
        self.notes = notes
        self.url = url
        self.repeats = repeats
        self.occurrenceMs = occurrenceMs
        self.isDetached = isDetached
        self.guestCount = guestCount
        self.modifiedMs = modifiedMs
    }

    public var isRepeating: Bool {
        repeats != nil || isDetached
    }
}

public struct EventDraft: Sendable, Equatable {
    public let calendarId: String
    public let title: String
    public let timing: EventTiming
    public let location: String
    public let notes: String
    public let url: String
}

public struct EventEdits: Sendable, Equatable {
    public let title: Edited<String>
    public let timing: Edited<EventTiming>
    public let location: Edited<String>
    public let notes: Edited<String>
    public let url: Edited<String>
}

public protocol EventStoring: Sendable {
    func listCalendars() -> [CalendarInfo]
    func findDefaultCalendar() -> CalendarInfo?
    func findEvent(_ target: EventTarget) -> CalendarEvent?
    func hasChangedDates(seriesId: String) -> Bool
    func addEvent(_ draft: EventDraft) throws -> CalendarEvent
    func editEvent(_ target: EventTarget, _ edits: EventEdits, check: (CalendarEvent) throws -> Void) throws -> CalendarEvent?
    func deleteEvent(_ target: EventTarget, check: (CalendarEvent) throws -> Void) throws -> Bool
}
