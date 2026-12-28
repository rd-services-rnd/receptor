import Foundation

public enum ReminderDue: Sendable, Equatable {
    case none
    case day(year: Int, month: Int, day: Int)
    case moment(ms: Int64, timeZoneId: String?)

    public func toMs(in zone: TimeZone) -> Int64? {
        switch self {
        case .none:
            nil
        case .day(let year, let month, let day):
            Int64(CalendarDay(year: year, month: month, day: day).toStart(in: zone).timeIntervalSince1970 * 1000)
        case .moment(let ms, _):
            ms
        }
    }
}

public enum ReminderPriority: String, Sendable, Equatable, CaseIterable {
    case none = "none"
    case low = "low"
    case medium = "medium"
    case high = "high"

    public var value: Int {
        switch self {
        case .none: 0
        case .low: 9
        case .medium: 5
        case .high: 1
        }
    }

    var label: String {
        rawValue.capitalized
    }

    static let choices = "high|medium|low|none"

    static func build(value: Int) -> ReminderPriority {
        switch value {
        case 1...4: .high
        case 5: .medium
        case 6...9: .low
        default: .none
        }
    }

    static func parse(_ text: String, option: String) throws -> ReminderPriority {
        guard let priority = ReminderPriority(rawValue: text) else {
            throw UsageError("--\(option) needs one of \(choices), got '\(text)'")
        }
        return priority
    }
}

public struct ReminderItem: Sendable, Equatable {
    public let id: String
    public let list: CalendarInfo
    public let title: String
    public let due: ReminderDue
    public let isDone: Bool
    public let completedMs: Int64?
    public let priority: Int
    public let notes: String?
    public let repeats: RepeatRule?
    public let alertsMs: [Int64]
    public let modifiedMs: Int64?

    public init(
        id: String,
        list: CalendarInfo,
        title: String,
        due: ReminderDue,
        isDone: Bool,
        completedMs: Int64?,
        priority: Int,
        notes: String?,
        repeats: RepeatRule?,
        alertsMs: [Int64],
        modifiedMs: Int64?
    ) {
        self.id = id
        self.list = list
        self.title = title
        self.due = due
        self.isDone = isDone
        self.completedMs = completedMs
        self.priority = priority
        self.notes = notes
        self.repeats = repeats
        self.alertsMs = alertsMs
        self.modifiedMs = modifiedMs
    }

    var hasAlertWhenDue: Bool {
        guard case .moment(let ms, _) = due else {
            return false
        }
        return alertsMs.contains(ms)
    }
}

public struct ReminderDraft: Sendable, Equatable {
    public let listId: String
    public let title: String
    public let due: ReminderDue
    public let priority: ReminderPriority
    public let notes: String

    public var alertMs: Int64? {
        due.alertMs
    }
}

public struct ReminderEdits: Sendable, Equatable {
    public let title: Edited<String>
    public let due: Edited<ReminderDue>
    public let priority: Edited<ReminderPriority>
    public let notes: Edited<String>
    public let isDone: Edited<Bool>
}

public struct ReminderAlertEdit: Sendable, Equatable {
    public let removedMs: Int64?
    public let addedMs: Int64?

    public static func build(from before: ReminderItem, to due: ReminderDue) -> ReminderAlertEdit {
        ReminderAlertEdit(removedMs: before.due.alertMs, addedMs: due.alertMs)
    }
}

extension ReminderDue {
    public func toParts() -> DateComponents? {
        switch self {
        case .none:
            return nil
        case .day(let year, let month, let day):
            return DateComponents(calendar: Calendar(identifier: .gregorian), year: year, month: month, day: day)
        case .moment(let ms, let timeZoneId):
            let calendar = CalendarDay.gregorian(in: timeZoneId.flatMap(TimeZone.init(identifier:)) ?? .current)
            return calendar.dateComponents(
                [.calendar, .timeZone, .year, .month, .day, .hour, .minute, .second],
                from: Date(timeIntervalSince1970: Double(ms) / 1000)
            )
        }
    }

    public func buildText(formatMoment: (Int64) -> String) -> String? {
        switch self {
        case .none: nil
        case .day(let year, let month, let day): CalendarDay(year: year, month: month, day: day).text
        case .moment(let ms, _): formatMoment(ms)
        }
    }

    public static func build(_ parts: DateComponents?, phoneZone: TimeZone) -> ReminderDue {
        guard let parts, let year = parts.year, let month = parts.month, let day = parts.day else {
            return .none
        }
        guard parts.hour != nil else {
            return .day(year: year, month: month, day: day)
        }
        let clock = DateComponents(
            year: year,
            month: month,
            day: day,
            hour: parts.hour,
            minute: parts.minute,
            second: parts.second
        )
        guard let date = CalendarDay.gregorian(in: parts.timeZone ?? phoneZone).date(from: clock) else {
            return .none
        }
        return .moment(ms: Int64((date.timeIntervalSince1970 * 1000).rounded()), timeZoneId: parts.timeZone?.identifier)
    }

    var isKeptInParts: Bool {
        Self.build(toParts(), phoneZone: .gmt).alertMs == alertMs
    }

    var alertMs: Int64? {
        guard case .moment(let ms, _) = self else {
            return nil
        }
        return ms
    }
}

public protocol ReminderStoring: Sendable {
    func listLists() -> [CalendarInfo]
    func findDefaultList() -> CalendarInfo?
    func findReminder(id: String) -> ReminderItem?
    func addReminder(_ draft: ReminderDraft) throws -> ReminderItem
    func editReminder(id: String, _ edits: ReminderEdits, check: (ReminderItem) throws -> Void) throws -> ReminderItem?
    func deleteReminder(id: String, check: (ReminderItem) throws -> Void) throws -> Bool
}
