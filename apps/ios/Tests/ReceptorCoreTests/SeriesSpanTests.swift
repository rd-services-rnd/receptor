import Foundation
import Testing
@testable import ReceptorCore

struct SeriesSpanTests {
    private static let day: TimeInterval = 86_400
    private let zone = ChangeFixtures.melbourne

    private func date(_ text: String) -> Date {
        Date(timeIntervalSince1970: Double(ChangeFixtures.ms(text)) / 1000)
    }

    private func buildSpan(firstHour: Int, now: String = "2027-06-15T12:00:00+10:00") -> SeriesSpan {
        SeriesSpan.build(
            firstStart: date(String(format: "2027-01-04T%02d:00:00+11:00", firstHour)),
            lastEnd: nil,
            now: date(now),
            zone: zone
        )
    }

    private func listEvents(_ span: SeriesSpan, atHour hour: Int, daysFromEnd: [Int]) -> [CalendarEvent] {
        daysFromEnd.compactMap { offset in
            let day = CalendarDay.build(span.end.addingTimeInterval(Double(offset) * Self.day), zone: zone)
            let clock = DateComponents(year: day.year, month: day.month, day: day.day, hour: hour)
            guard let start = CalendarDay.gregorian(in: zone).date(from: clock), span.contains(start) else {
                return nil
            }
            let ms = Int64(start.timeIntervalSince1970 * 1000)
            return ChangeFixtures.event(
                timing: EventTiming(startMs: ms, endMs: ms + 3_600_000, isAllDay: false, timeZoneId: zone.identifier),
                repeats: ChangeFixtures.weekly,
                occurrenceMs: ms
            )
        }
    }

    @Test(arguments: [(10, 14), (14, 10), (0, 23), (23, 0)])
    func aNewTimeAtMiddayNeitherLosesNorAddsTheLastDayOfAnEndlessDailyEvent(from: Int, to: Int) {
        let span = buildSpan(firstHour: from)
        let before = listEvents(span, atHour: from, daysFromEnd: Array(-4...3))
        let after = listEvents(span, atHour: to, daysFromEnd: Array(-4...3))
        #expect(before.count >= 4)
        #expect(SeriesKeep.build(before: before, after: after, zone: zone).isKept)
    }

    @Test(arguments: [(10, 14), (14, 10)])
    func aWeeklyDateOnTheBoundaryDayIsOnNeitherSide(from: Int, to: Int) {
        let span = buildSpan(firstHour: from)
        let before = listEvents(span, atHour: from, daysFromEnd: [-14, -7, 0])
        let after = listEvents(span, atHour: to, daysFromEnd: [-14, -7, 0])
        #expect(before.count == 2)
        #expect(SeriesKeep.build(before: before, after: after, zone: zone).isKept)
    }

    @Test func aSeriesThatEndsIsSearchedAYearPastItsEnd() {
        let lastEnd = date("2027-03-01T09:00:00+11:00")
        let span = SeriesSpan.build(
            firstStart: date("2027-01-04T10:00:00+11:00"),
            lastEnd: lastEnd,
            now: date("2027-06-15T12:00:00+10:00"),
            zone: zone
        )
        #expect(span.contains(lastEnd.addingTimeInterval(364 * Self.day)))
        #expect(!span.contains(lastEnd.addingTimeInterval(367 * Self.day)))
    }

    @Test func theWindowsCoverAYearPastTheEndWithNoGap() throws {
        let span = buildSpan(firstHour: 10)
        let windows = span.listWindows()
        #expect(windows.first?.start == span.start)
        #expect(windows.last?.end == span.end.addingTimeInterval(SeriesSpan.longYearSeconds))
        #expect(zip(windows, windows.dropFirst()).allSatisfy { $0.end == $1.start })
        #expect(windows.allSatisfy { $0.duration <= 3 * SeriesSpan.longYearSeconds })
    }
}
