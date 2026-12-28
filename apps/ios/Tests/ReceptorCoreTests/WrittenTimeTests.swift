import Foundation
import Testing
@testable import ReceptorCore

struct WrittenTimeTests {
    private let zone = ChangeFixtures.melbourne

    private func parse(_ text: String) throws -> WrittenTime {
        try WrittenTime.parse(text, option: "start", zone: zone)
    }

    @Test func aTimeWithoutAnOffsetIsInTheGivenZone() throws {
        #expect(try parse("2026-07-03T09:00") == .moment(ChangeFixtures.ms("2026-07-03T09:00:00+10:00")))
        #expect(try parse("2026-01-03T09:00") == .moment(ChangeFixtures.ms("2026-01-03T09:00:00+11:00")))
    }

    @Test func anOffsetWinsOverTheZone() throws {
        #expect(try parse("2026-07-03T09:00Z") == .moment(ChangeFixtures.ms("2026-07-03T09:00:00Z")))
        #expect(try parse("2026-07-03 09:00:30-04:30") == .moment(ChangeFixtures.ms("2026-07-03T09:00:30-04:30")))
    }

    @Test func aDateAloneIsADay() throws {
        #expect(try parse("2028-02-29") == .day(CalendarDay(year: 2028, month: 2, day: 29)))
    }

    @Test(arguments: [
        "", "tomorrow", "2h", "2026-02-29", "2026-13-01", "2026-04-31", "1800-01-01", "2026-07-03T24:00",
        "2026-07-03T09:60", "2026-07-03T9:00", "2026-07-03T09:00+15:00", "2026-07-03T09:00+10", "2026-07-03T09:00 tomorrow",
    ])
    func unreadableTimesAreRefused(text: String) {
        #expect(throws: UsageError.self) { try parse(text) }
    }

    @Test func aTimeSkippedWhenClocksGoForwardIsRefused() {
        #expect(throws: UsageError("--start is a time that is skipped when the clocks change in Australia/Melbourne")) {
            try parse("2026-10-04T02:30")
        }
    }

    @Test func aTimeThatHappensTwiceNeedsAnOffset() throws {
        #expect(throws: UsageError.self) { try parse("2026-04-05T02:30") }
        let first = try parse("2026-04-05T02:30+11:00")
        let second = try parse("2026-04-05T02:30+10:00")
        #expect(first == .moment(ChangeFixtures.ms("2026-04-04T15:30:00Z")))
        #expect(second == .moment(ChangeFixtures.ms("2026-04-04T16:30:00Z")))
    }

    @Test func timesBesideAClockChangeAreReadOnce() throws {
        #expect(try parse("2026-10-04T01:59") == .moment(ChangeFixtures.ms("2026-10-04T01:59:00+10:00")))
        #expect(try parse("2026-10-04T03:00") == .moment(ChangeFixtures.ms("2026-10-04T03:00:00+11:00")))
        #expect(try parse("2026-04-05T03:00") == .moment(ChangeFixtures.ms("2026-04-05T03:00:00+10:00")))
    }

    @Test(arguments: [("2026-10-04", 23), ("2026-04-05", 25), ("2026-07-03", 24)])
    func aDayLastsUntilTheNextDayStarts(text: String, hours: Int) throws {
        guard case .day(let day) = try parse(text) else {
            Issue.record("not a day")
            return
        }
        #expect(Int(day.toLastSecond(in: zone).timeIntervalSince(day.toStart(in: zone))) == hours * 3600 - 1)
    }

    @Test func aDayStartsAtItsFirstMomentWhereMidnightIsSkipped() throws {
        let santiago = try #require(TimeZone(identifier: "America/Santiago"))
        let start = CalendarDay(year: 2026, month: 9, day: 6).toStart(in: santiago)
        #expect(CalendarDay.build(start, zone: santiago) == CalendarDay(year: 2026, month: 9, day: 6))
        #expect(CalendarDay.build(start.addingTimeInterval(-1), zone: santiago) == CalendarDay(year: 2026, month: 9, day: 5))
    }
}
