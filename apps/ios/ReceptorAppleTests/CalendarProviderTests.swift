import Foundation
import ReceptorCore
import ReceptorProtocol
import Testing
@testable import Receptor

final class FakeCalendarSource: CalendarSource, @unchecked Sendable {
    let access: FakeAccess
    let calendars: [CalendarInfo]
    let events: [CalendarEvent]
    let stored: FakeItem<CalendarEvent>
    private(set) var asked: (fromMs: Int64, toMs: Int64, calendarId: String?)?

    init(
        access: FakeAccess,
        events: [CalendarEvent] = [],
        calendars: [CalendarInfo] = [CalendarInfo(id: "K1", title: "Home", source: "iCloud", isWritable: true)]
    ) {
        self.access = access
        self.calendars = calendars
        self.events = events
        stored = FakeItem(events.first)
    }

    func findAccess() -> IosAccess { access.find() }
    func askAccess() async -> IosAccess { access.ask() }
    func listCalendars() -> [CalendarInfo] { calendars }

    func listEvents(fromMs: Int64, toMs: Int64, calendarId: String?) -> [CalendarEvent] {
        asked = (fromMs, toMs, calendarId)
        return events
    }
}

struct CalendarProviderTests {
    static let dinner = CalendarEvent(
        id: "E1",
        calendar: CalendarInfo(id: "K1", title: "Home", source: "iCloud", isWritable: true),
        title: "Dinner",
        timing: EventTiming(startMs: 1_765_738_800_000, endMs: 1_765_746_000_000, isAllDay: false, timeZoneId: nil),
        location: "Kitchen",
        notes: nil,
        url: nil,
        repeats: nil,
        occurrenceMs: nil,
        isDetached: false,
        guestCount: 0,
        modifiedMs: nil
    )

    @Test func aBusyMonthSaysThereIsMore() async throws {
        let source = FakeCalendarSource(access: FakeAccess(.granted), events: Array(repeating: Self.dinner, count: 3))
        let provider = CalendarProvider(source: source, environment: CapabilityFixture.buildEnvironment())

        let cut = try await CapabilityFixture.run(provider, "calendar events --limit 2 --fields id")
        let whole = try await CapabilityFixture.run(provider, "calendar events --limit 3 --fields id")

        #expect(cut.output == "id\nE1\nE1\n\(ListLimit.buildMoreNote(shown: 2))\n")
        #expect(whole.output == "id\nE1\nE1\nE1\n")
    }

    @Test func aRepeatingEventWithGuestsShowsWhatAChangeNeeds() async throws {
        let event = CalendarEvent(
            id: "E3",
            calendar: Self.dinner.calendar,
            title: "Dinner",
            timing: EventTiming(startMs: 1_765_738_800_000, endMs: 1_765_746_000_000, isAllDay: false, timeZoneId: "Asia/Colombo"),
            location: nil,
            notes: nil,
            url: nil,
            repeats: RepeatRule(unit: .week, interval: 1, rule: ""),
            occurrenceMs: 1_765_738_800_000,
            isDetached: false,
            guestCount: 3,
            modifiedMs: nil
        )
        let source = FakeCalendarSource(access: FakeAccess(.granted), events: [event])
        let provider = CalendarProvider(source: source, environment: CapabilityFixture.buildEnvironment())

        let outcome = try await CapabilityFixture.run(provider, "calendar events --json --fields id,tz,repeats,occurrence,guests")

        #expect(outcome == .ok(
            "{\"id\":\"E3\",\"tz\":\"Asia/Colombo\",\"repeats\":true,\"occurrence\":\"2025-12-14T19:00:00Z\",\"guests\":3}\n"
        ))
    }

    @Test func listShowsEachCalendar() async throws {
        let provider = CalendarProvider(source: FakeCalendarSource(access: FakeAccess(.granted)), environment: CapabilityFixture.buildEnvironment())

        let outcome = try await CapabilityFixture.run(provider, "calendar list")

        #expect(outcome == .ok("id\ttitle\tsource\twritable\nK1\tHome\tiCloud\ttrue\n"))
    }

    @Test func eventsDefaultToTheNextSevenDays() async throws {
        let source = FakeCalendarSource(access: FakeAccess(.granted), events: [Self.dinner])
        let provider = CalendarProvider(source: source, environment: CapabilityFixture.buildEnvironment())

        let outcome = try await CapabilityFixture.run(provider, "calendar events --json")

        #expect(source.asked?.fromMs == CapabilityFixture.nowMs)
        #expect(source.asked?.toMs == CapabilityFixture.nowMs + 7 * 86_400_000)
        #expect(outcome == .ok(
            "{\"id\":\"E1\",\"calendar\":\"Home\",\"title\":\"Dinner\",\"start\":\"2025-12-14T19:00:00Z\","
                + "\"end\":\"2025-12-14T21:00:00Z\",\"all_day\":false,\"location\":\"Kitchen\"}\n"
        ))
    }

    @Test func fromAndToAndCalendarReachTheSource() async throws {
        let source = FakeCalendarSource(access: FakeAccess(.granted))
        let provider = CalendarProvider(source: source, environment: CapabilityFixture.buildEnvironment())

        _ = try await CapabilityFixture.run(provider, "calendar events --from 2026-01-01 --to 2026-01-02 --calendar K1")

        #expect(source.asked?.fromMs == 1_767_225_600_000)
        #expect(source.asked?.toMs == 1_767_312_000_000)
        #expect(source.asked?.calendarId == "K1")
    }

    @Test func anUnknownCalendarIsNotFound() async throws {
        let provider = CalendarProvider(source: FakeCalendarSource(access: FakeAccess(.granted)), environment: CapabilityFixture.buildEnvironment())

        let outcome = try await CapabilityFixture.run(provider, "calendar events --calendar Q")

        #expect(outcome.output.hasPrefix("receptor: not-found: No calendar with id Q."))
    }

    @Test func toBeforeFromIsAUsageError() async throws {
        let provider = CalendarProvider(source: FakeCalendarSource(access: FakeAccess(.granted)), environment: CapabilityFixture.buildEnvironment())

        let outcome = try await CapabilityFixture.run(provider, "calendar events --from 2026-01-02 --to 2026-01-01")

        #expect(outcome.exitCode == .usage)
    }

    @Test func addOnlyAccessCannotRead() async throws {
        let provider = CalendarProvider(source: FakeCalendarSource(access: FakeAccess(.writeOnly)), environment: CapabilityFixture.buildEnvironment())

        let outcome = try await CapabilityFixture.run(provider, "calendar list")

        #expect(outcome.exitCode == .unavailable)
        #expect(outcome.output.hasPrefix("receptor: unavailable: iOS lets Receptor add to Calendar but not read it."))
    }
}
