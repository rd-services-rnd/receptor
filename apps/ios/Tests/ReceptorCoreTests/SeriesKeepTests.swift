import Foundation
import Testing
@testable import ReceptorCore

struct SeriesKeepTests {
    private func date(_ day: Int, hour: Int = 9, slotHour: Int = 9, minutes: Int = 60, title: String = "Lunch", isDetached: Bool = false) -> CalendarEvent {
        let start = ChangeFixtures.ms(String(format: "2026-07-%02dT%02d:00:00+10:00", day, hour))
        return ChangeFixtures.event(
            title: title,
            timing: EventTiming(
                startMs: start,
                endMs: start + Int64(minutes) * EventTiming.msPerMinute,
                isAllDay: false,
                timeZoneId: ChangeFixtures.melbourne.identifier
            ),
            repeats: ChangeFixtures.weekly,
            occurrenceMs: ChangeFixtures.ms(String(format: "2026-07-%02dT%02d:00:00+10:00", day, slotHour)),
            isDetached: isDetached
        )
    }

    private func build(_ before: [CalendarEvent], _ after: [CalendarEvent]) -> SeriesKeep {
        SeriesKeep.build(before: before, after: after, zone: ChangeFixtures.melbourne)
    }

    @Test func aSeriesWithNoOwnDatesNeedsNothing() {
        let keep = build([date(3), date(10)], [date(3, hour: 11, slotHour: 11), date(10, hour: 11, slotHour: 11)])
        #expect(keep.isKept)
    }

    @Test func aDeletedDateThatCameBackIsNamed() {
        let keep = build([date(3), date(17)], [3, 10, 17].map { date($0, hour: 11, slotHour: 11) })
        #expect(keep.returnedIndexes == [1])
        #expect(keep.restores.isEmpty)
        #expect(!keep.isKept)
    }

    @Test func aDateChangedOnItsOwnGoesBackToWhatItWas() {
        let own = date(10, hour: 13, title: "Long lunch", isDetached: true)
        let resized = date(10, hour: 13, slotHour: 11, minutes: 45, title: "Long lunch", isDetached: true)
        let keep = build([date(3), own], [date(3, hour: 11, slotHour: 11), resized])
        #expect(keep.returnedIndexes.isEmpty)
        #expect(keep.restores == [SeriesKeep.Restore(index: 1, event: own)])
        let untouched = date(10, hour: 13, slotHour: 11, title: "Long lunch", isDetached: true)
        #expect(build([own], [untouched]).isKept)
    }

    @Test func aDateThatIsGoneIsNeverCalledKept() {
        let keep = build([date(3), date(10)], [date(3, hour: 11, slotHour: 11)])
        #expect(!keep.isKept)
        expectRefusal(.failed, "That change would remove a date from the series. Nothing was done.") { try keep.requireKept() }
    }

    @Test func aDateThatCannotBeKeptIsRefused() {
        let keep = build([date(3)], [date(3), date(10)])
        expectRefusal(.failed, "Dates changed or deleted on their own can't be kept. Nothing was done.") { try keep.requireKept() }
        #expect(throws: Never.self) { try build([date(3)], [date(3)]).requireKept() }
    }

    @Test func aDayIsTheSeriesOwnDayAcrossAClockChange() {
        let before = ChangeFixtures.event(occurrenceMs: ChangeFixtures.ms("2027-04-07T00:30:00+10:00"))
        let after = ChangeFixtures.event(occurrenceMs: ChangeFixtures.ms("2027-04-07T23:30:00+10:00"))
        #expect(build([before], [after]).isKept)
    }
}
