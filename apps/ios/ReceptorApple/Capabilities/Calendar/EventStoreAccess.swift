import EventKit
import Foundation
import ReceptorCore

enum EventStoreAccess {
    static func toAccess(_ status: EKAuthorizationStatus) -> IosAccess {
        switch status {
        case .notDetermined: .notAsked
        case .restricted: .restricted
        case .denied: .denied
        case .fullAccess: .granted
        case .writeOnly: .writeOnly
        default: .denied
        }
    }

    static func toInfo(_ calendar: EKCalendar) -> CalendarInfo {
        CalendarInfo(
            id: calendar.calendarIdentifier,
            title: calendar.title,
            source: calendar.source?.title ?? "",
            isWritable: calendar.allowsContentModifications
        )
    }

    static func findRepeatRule(_ item: EKCalendarItem) -> RepeatRule? {
        guard let rule = item.recurrenceRules?.first else {
            return nil
        }
        let unit: RepeatRule.Unit = switch rule.frequency {
        case .daily: .day
        case .weekly: .week
        case .monthly: .month
        case .yearly: .year
        @unknown default: .day
        }
        return RepeatRule(unit: unit, interval: rule.interval, rule: buildRuleText(rule))
    }

    private static func buildRuleText(_ rule: EKRecurrenceRule) -> String {
        let weekdays = rule.daysOfTheWeek?.map { "\($0.weekNumber)/\($0.dayOfTheWeek.rawValue)" }
        let fields: [(name: String, values: [String]?)] = [
            ("frequency", ["\(rule.frequency.rawValue)"]),
            ("interval", ["\(rule.interval)"]),
            ("weekStart", ["\(rule.firstDayOfTheWeek)"]),
            ("weekdays", weekdays),
            ("monthDays", rule.daysOfTheMonth?.map(\.stringValue)),
            ("yearDays", rule.daysOfTheYear?.map(\.stringValue)),
            ("weeks", rule.weeksOfTheYear?.map(\.stringValue)),
            ("months", rule.monthsOfTheYear?.map(\.stringValue)),
            ("positions", rule.setPositions?.map(\.stringValue)),
            ("until", rule.recurrenceEnd?.endDate.map { ["\(CommandTime.toMs($0))"] }),
            ("count", rule.recurrenceEnd.map { ["\($0.occurrenceCount)"] }),
        ]
        return fields.compactMap { field in
            field.values.map { "\(field.name)=\($0.joined(separator: ","))" }
        }.joined(separator: ";")
    }

    static func toStored(_ text: String) -> String? {
        text.isEmpty ? nil : text
    }

    static func requireCalendar(_ id: String, in store: EKEventStore) throws -> EKCalendar {
        guard let calendar = store.calendar(withIdentifier: id) else {
            throw EventStoreError.calendarMissing
        }
        return calendar
    }
}

enum EventStoreError: Error {
    case calendarMissing
}
