#if targetEnvironment(simulator)
import EventKit
import Foundation
@testable import Receptor
@testable import ReceptorCore
import Testing

@Suite(.serialized, .enabled(if: EKEventStore.authorizationStatus(for: .event) == .fullAccess))
struct SystemCalendarSeriesTests {
    enum End {
        case never
        case afterSixDates
        case aDayAfterTheLastDate
        case onTheLastDate
    }

    private static let start = Date(timeIntervalSince1970: 1_799_020_800)
    private static let hour: TimeInterval = 3600
    private static let day: TimeInterval = 24 * hour
    private static let week: TimeInterval = 7 * day
    private static let manyModels = 60
    private static let changeReachesStores: Duration = .seconds(2)

    @Test(arguments: [End.never, .afterSixDates, .aDayAfterTheLastDate])
    func aNewTimeLeavesDeletedAndChangedDatesAsTheyWere(end: End) throws {
        let fixture = try Fixture(end: end)
        defer { fixture.delete() }
        try fixture.deleteDate(1)
        try fixture.changeDate(2) { $0.title = "Own title" }
        try fixture.changeDate(3) {
            $0.startDate = $0.startDate.addingTimeInterval(2 * Self.hour)
            $0.endDate = $0.endDate.addingTimeInterval(2 * Self.hour)
        }
        let own = try fixture.listDates()[1...2]
        _ = try fixture.edit(timing: fixture.buildTiming(shift: Self.hour, length: Self.hour / 2))
        let dates = try fixture.listDates()
        #expect(dates.map(\.day) == [0, 2, 3, 4, 5])
        #expect(dates[1...2] == own)
        #expect(dates.map(\.startOffset) == [1, 0, 2, 1, 1].map { $0 * Self.hour })
        #expect(dates.map(\.length) == [0.5, 1, 1, 0.5, 0.5].map { $0 * Self.hour })
    }

    @Test(arguments: [(10.0, 14.0), (14.0, 10.0)])
    func aNewTimeAtMiddayKeepsEveryDateOfAnEndlessDailyEvent(fromHour: Double, toHour: Double) throws {
        let now = Self.start.addingTimeInterval(10 * Self.day + 12 * Self.hour)
        let boundary = now.addingTimeInterval(20 * SeriesSpan.longYearSeconds)
        let fixture = try Fixture(end: .never, frequency: .daily, firstStart: Self.start.addingTimeInterval(fromHour * Self.hour))
        defer { fixture.delete() }
        let timing = try fixture.buildTiming(shift: (toHour - fromHour) * Self.hour, length: Self.hour)
        #expect(try fixture.edit(timing: timing, now: now) != nil)
        #expect(try fixture.countDates(from: boundary.addingTimeInterval(-3 * Self.day), to: boundary.addingTimeInterval(3 * Self.day)) == 6)
    }

    @Test func aTimeThatWouldDropTheLastDateChangesNothing() throws {
        let fixture = try Fixture(end: .onTheLastDate)
        defer { fixture.delete() }
        let before = try fixture.listDates()
        #expect(throws: CommandFailure.self) {
            _ = try fixture.edit(timing: fixture.buildTiming(shift: Self.hour, length: Self.hour))
        }
        #expect(try fixture.listDates() == before)
    }

    @Test func aSeriesWhoseFirstDateIsDeletedIsLeftAlone() throws {
        let fixture = try Fixture(end: .never)
        defer { fixture.delete() }
        let timing = try fixture.buildTiming(shift: Self.hour, length: Self.hour)
        try fixture.deleteDate(0)
        let before = try fixture.listDates()
        #expect(try fixture.edit(timing: timing) == nil)
        #expect(try fixture.listDates() == before)
    }

    @Test func otherDatesCanBeChangedOneAtATimeOnceTheFirstIsDeleted() throws {
        let fixture = try Fixture(end: .never)
        defer { fixture.delete() }
        try fixture.deleteDate(0)
        #expect(try fixture.edit(date: 2, title: "Own title") != nil)
        #expect(try fixture.listDates().map(\.title) == ["Lunch", "Own title", "Lunch", "Lunch", "Lunch"])
    }

    @Test func newNotesLeaveAChangedDateAsItWas() throws {
        let fixture = try Fixture(end: .never)
        defer { fixture.delete() }
        try fixture.changeDate(2) { $0.title = "Own title" }
        _ = try fixture.edit(notes: "Bring mugs")
        #expect(try fixture.listDates().map(\.notes) == ["Bring mugs", "Bring mugs", nil, "Bring mugs", "Bring mugs", "Bring mugs"])
    }

    @Test func onlyADateChangedOnItsOwnCountsAsChanged() throws {
        let fixture = try Fixture(end: .never)
        defer { fixture.delete() }
        try fixture.deleteDate(1)
        #expect(!SystemCalendarSource(store: EKEventStore()).hasChangedDates(seriesId: fixture.id))
        try fixture.changeDate(2) { $0.title = "Own title" }
        #expect(SystemCalendarSource(store: EKEventStore()).hasChangedDates(seriesId: fixture.id))
    }

    @Test func accessSourcesKeptByManyModelsLeaveTheCalendarReadableAfterAChange() async throws {
        let kept = (0..<Self.manyModels).map { _ in CapabilityProviders.buildAccessSources() }
        let fixture = try Fixture(end: .never)
        defer { fixture.delete() }
        try await Task.sleep(for: Self.changeReachesStores)
        #expect(try fixture.listDates().count == 6)
        #expect(kept.count == Self.manyModels)
    }

    struct SeriesDay: Equatable {
        let day: Int
        let startOffset: TimeInterval
        let length: TimeInterval
        let title: String
        let notes: String?
    }

    private struct Fixture {
        let store = EKEventStore()
        let calendar: EKCalendar
        let id: String

        init(end: End, frequency: EKRecurrenceFrequency = .weekly, firstStart: Date = start) throws {
            calendar = EKCalendar(for: .event, eventStore: store)
            calendar.title = "Receptor test"
            calendar.source = try #require(store.defaultCalendarForNewEvents?.source)
            try store.saveCalendar(calendar, commit: true)
            let event = EKEvent(eventStore: store)
            event.calendar = calendar
            event.title = "Lunch"
            event.startDate = firstStart
            event.endDate = firstStart.addingTimeInterval(hour)
            event.timeZone = .gmt
            event.addRecurrenceRule(EKRecurrenceRule(recurrenceWith: frequency, interval: 1, end: Self.buildEnd(end)))
            try store.save(event, span: .futureEvents, commit: true)
            id = try #require(event.eventIdentifier)
        }

        func delete() {
            do {
                try store.removeCalendar(calendar, commit: true)
            } catch {
                Issue.record(error)
            }
        }

        func deleteDate(_ index: Int) throws {
            try store.remove(findDate(index), span: .thisEvent, commit: true)
        }

        func changeDate(_ index: Int, _ change: (EKEvent) -> Void) throws {
            let event = try findDate(index)
            change(event)
            try store.save(event, span: .thisEvent, commit: true)
        }

        func buildTiming(shift: TimeInterval, length: TimeInterval) throws -> EventTiming {
            let first = try #require(SystemCalendarSource(store: store).findEvent(.series(id: id)))
            let startMs = first.timing.startMs + Int64(shift * 1000)
            return EventTiming(startMs: startMs, endMs: startMs + Int64(length * 1000), isAllDay: false, timeZoneId: first.timing.timeZoneId)
        }

        func edit(timing: EventTiming? = nil, notes: String? = nil, now: Date = .now) throws -> CalendarEvent? {
            let edits = EventEdits(
                title: .kept,
                timing: timing.map { .set($0) } ?? .kept,
                location: .kept,
                notes: notes.map { .set($0) } ?? .kept,
                url: .kept
            )
            return try SystemCalendarSource(store: EKEventStore(), findNow: { now }).editEvent(.series(id: id), edits) { _ in }
        }

        func edit(date index: Int, title: String) throws -> CalendarEvent? {
            let startMs = Int64(start.addingTimeInterval(Double(index) * week).timeIntervalSince1970 * 1000)
            let edits = EventEdits(title: .set(title), timing: .kept, location: .kept, notes: .kept, url: .kept)
            return try SystemCalendarSource(store: EKEventStore())
                .editEvent(.occurrence(id: id, startMs: startMs), edits) { _ in }
        }

        func countDates(from: Date, to: Date) throws -> Int {
            let fresh = EKEventStore()
            let calendar = try #require(fresh.calendar(withIdentifier: calendar.calendarIdentifier))
            return fresh.events(matching: fresh.predicateForEvents(withStart: from, end: to, calendars: [calendar])).count
        }

        func listDates() throws -> [SeriesDay] {
            let fresh = EKEventStore()
            let calendar = try #require(fresh.calendar(withIdentifier: calendar.calendarIdentifier))
            let predicate = fresh.predicateForEvents(
                withStart: start.addingTimeInterval(-week),
                end: start.addingTimeInterval(5.5 * week),
                calendars: [calendar]
            )
            return fresh.events(matching: predicate).sorted { $0.startDate < $1.startDate }.map { event in
                let offset = event.startDate.timeIntervalSince(start)
                let day = Int((offset / week).rounded(.down))
                return SeriesDay(
                    day: day,
                    startOffset: offset - Double(day) * week,
                    length: event.endDate.timeIntervalSince(event.startDate),
                    title: event.title,
                    notes: event.notes
                )
            }
        }

        private func findDate(_ index: Int) throws -> EKEvent {
            let date = start.addingTimeInterval(Double(index) * week)
            let predicate = store.predicateForEvents(withStart: date, end: date.addingTimeInterval(hour), calendars: [calendar])
            return try #require(store.events(matching: predicate).first)
        }

        private static func buildEnd(_ end: End) -> EKRecurrenceEnd? {
            switch end {
            case .never: nil
            case .afterSixDates: EKRecurrenceEnd(occurrenceCount: 6)
            case .aDayAfterTheLastDate: EKRecurrenceEnd(end: start.addingTimeInterval(5 * week + 24 * hour))
            case .onTheLastDate: EKRecurrenceEnd(end: start.addingTimeInterval(5 * week))
            }
        }
    }
}
#endif
