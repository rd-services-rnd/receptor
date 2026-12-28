import Foundation
import Testing
@testable import Receptor

struct PastDayTests {
    private static let locale = Locale(identifier: "en_GB")
    private static let melbourne = TimeZone(identifier: "Australia/Melbourne")!
    private static let now = "2026-12-28T00:10:00+11:00"

    private static var calendar: Calendar {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = melbourne
        return calendar
    }

    private func toDate(_ text: String) throws -> Date {
        try #require(ISO8601DateFormatter().date(from: text))
    }

    private func toMs(_ text: String) throws -> Int64 {
        Int64(try toDate(text).timeIntervalSince1970 * TimeText.millisecondsPerSecond)
    }

    private func find(_ text: String) throws -> PastDay {
        PastDay.find(try toDate(text), now: try toDate(Self.now), calendar: Self.calendar, locale: Self.locale)
    }

    private func buildClockOrDay(_ text: String) throws -> String {
        PastDay.buildClockOrDay(try toMs(text), nowMs: try toMs(Self.now), calendar: Self.calendar, locale: Self.locale)
    }

    @Test func aDayChangesAtMidnightAndNotAfterOneDay() throws {
        #expect(try find("2026-12-28T00:00:00+11:00") == .today)
        #expect(try find("2026-12-27T23:59:00+11:00") == .yesterday)
        #expect(try find("2026-12-27T00:00:00+11:00") == .yesterday)
    }

    @Test func theLastWeekIsNamedByWeekday() throws {
        #expect(try find("2026-12-26T12:29:00+11:00") == .weekday("Saturday"))
        #expect(try find("2026-12-22T00:00:00+11:00") == .weekday("Tuesday"))
    }

    @Test func anOlderDayIsNamedByDate() throws {
        #expect(try find("2026-12-21T23:59:00+11:00") == .date("21 December"))
    }

    @Test func aDayIsCountedInTheCalendarsOwnTimeZone() throws {
        #expect(try find("2026-12-27T13:30:00Z") == .today)
    }

    @Test func aTimeFromAnEarlierDayNamesTheDayFirst() throws {
        let words = [
            ("2026-12-28T00:05:00+11:00", ""),
            ("2026-12-27T12:29:00+11:00", "yesterday at "),
            ("2026-12-26T12:29:00+11:00", "on Saturday at "),
            ("2026-12-21T12:29:00+11:00", "on 21 December at "),
        ]
        for (written, day) in words {
            let ms = try toMs(written)
            let shown = PastDay.buildClockWithDay(ms, nowMs: try toMs(Self.now), calendar: Self.calendar, locale: Self.locale)
            #expect(shown == day + TimeText.buildClock(ms))
        }
    }

    @Test func aRowShowsTheClockOnlyForToday() throws {
        let today = "2026-12-28T00:05:00+11:00"
        #expect(try buildClockOrDay(today) == TimeText.buildClock(try toMs(today)))
        #expect(try buildClockOrDay("2026-12-27T12:29:00+11:00") == "Yesterday")
        #expect(try buildClockOrDay("2026-12-26T12:29:00+11:00") == "Saturday")
        #expect(try buildClockOrDay("2026-12-21T12:29:00+11:00") == "21 December")
    }
}
