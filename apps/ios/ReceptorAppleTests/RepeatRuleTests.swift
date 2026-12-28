import EventKit
import Foundation
@testable import Receptor
import ReceptorCore
import Testing

struct RepeatRuleTests {
    private static let end = Date(timeIntervalSince1970: 1_797_901_200)
    private let store = EKEventStore()

    @Test func readingTheSameRuleTwiceGivesTheSameValue() throws {
        let first = try readRule(days: [.monday, .wednesday], end: EKRecurrenceEnd(end: Self.end))
        let second = try readRule(days: [.monday, .wednesday], end: EKRecurrenceEnd(end: Self.end))
        #expect(first == second)
        #expect(first.unit == .week)
        #expect(first.interval == 2)
    }

    @Test func anotherDayOrAnotherEndGivesAnotherValue() throws {
        let original = try readRule(days: [.monday], end: nil)
        #expect(try readRule(days: [.tuesday], end: nil) != original)
        #expect(try readRule(days: [.monday], end: EKRecurrenceEnd(end: Self.end)) != original)
        #expect(try readRule(days: [.monday], end: EKRecurrenceEnd(occurrenceCount: 4)) != original)
    }

    private func readRule(days: [EKWeekday], end: EKRecurrenceEnd?) throws -> RepeatRule {
        let event = EKEvent(eventStore: store)
        event.addRecurrenceRule(EKRecurrenceRule(
            recurrenceWith: .weekly,
            interval: 2,
            daysOfTheWeek: days.map { EKRecurrenceDayOfWeek($0) },
            daysOfTheMonth: nil,
            monthsOfTheYear: nil,
            weeksOfTheYear: nil,
            daysOfTheYear: nil,
            setPositions: nil,
            end: end
        ))
        return try #require(EventStoreAccess.findRepeatRule(event))
    }
}
