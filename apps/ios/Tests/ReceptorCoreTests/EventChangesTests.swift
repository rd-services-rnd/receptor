import Foundation
import ReceptorProtocol
import Testing
@testable import ReceptorCore

struct EventChangesTests {
    private let time = ChangeFixtures.time

    private func prepare(_ store: FakeEventStore, _ argv: String...) throws -> PreparedChange<ChangeResult<CalendarEvent>> {
        try EventChanges(store: store, time: time).prepare(IosCommandCall.parse(argv: ["calendar"] + argv))
    }

    private func moment(_ text: String, zone: String? = nil) -> String {
        time.buildMoment(ChangeFixtures.ms(text), zoneId: zone)
    }

    @Test func addShowsEveryValueThenWritesThem() async throws {
        let store = FakeEventStore()
        let change = try prepare(
            store, "add", "--title", "Dentist", "--start", "2026-07-03T09:00", "--end", "2026-07-03T10:00",
            "--location", "1 High St", "--url", "https://example.com", "--notes", "Bring card\nPark behind"
        )
        #expect(change.preview == ChangePreview(kind: .add, item: "Dentist, \(time.buildDay(ChangeFixtures.dentistTiming.startMs))", rows: [
            .fact(label: "Title", value: "Dentist"),
            .fact(label: "Starts", value: moment("2026-07-03T09:00:00+10:00")),
            .fact(label: "Ends", value: moment("2026-07-03T10:00:00+10:00")),
            .fact(label: "Calendar", value: "Home"),
            .fact(label: "Location", value: "1 High St"),
            .fact(label: "Link", value: "https://example.com"),
            .fact(label: "Notes", value: "Bring card\nPark behind"),
        ]))
        _ = try await change.commit()
        #expect(store.state.item?.timing == ChangeFixtures.dentistTiming)
    }

    @Test func anEventInAnotherZoneKeepsItAndSaysSo() async throws {
        let store = FakeEventStore()
        let change = try prepare(
            store, "add", "--title", "Call", "--start", "2026-07-03T09:00", "--end", "2026-07-03T09:30", "--tz", "Asia/Colombo"
        )
        guard case .fact(_, let starts) = change.preview.rows[1] else {
            Issue.record("no start row")
            return
        }
        #expect(starts.hasSuffix("(Colombo time)"))
        _ = try await change.commit()
        #expect(store.state.item?.timing.startMs == ChangeFixtures.ms("2026-07-03T09:00:00+05:30"))
        #expect(store.state.item?.timing.timeZoneId == "Asia/Colombo")
    }

    @Test func anAllDayEventRunsToTheEndOfItsLastDayAcrossAClockChange() async throws {
        let store = FakeEventStore()
        let change = try prepare(store, "add", "--title", "Trip", "--start", "2026-10-03", "--end", "2026-10-04", "--all-day")
        #expect(change.preview.rows.contains(.fact(label: "All day", value: "Yes")))
        #expect(change.preview.rows.contains(.fact(label: "Ends", value: time.buildDay(ChangeFixtures.ms("2026-10-04T12:00:00+11:00")))))
        _ = try await change.commit()
        #expect(store.state.item?.timing == EventTiming(
            startMs: ChangeFixtures.ms("2026-10-03T00:00:00+10:00"),
            endMs: ChangeFixtures.ms("2026-10-04T23:59:59+11:00"),
            isAllDay: true,
            timeZoneId: nil
        ))
    }

    @Test(arguments: [
        ["--title", "A"],
        ["--title", "A", "--start", "2026-07-03T09:00"],
        ["--start", "2026-07-03T09:00", "--end", "2026-07-03T10:00"],
        ["--title", "", "--start", "2026-07-03T09:00", "--end", "2026-07-03T10:00"],
        ["--title", "A", "--start", "2026-07-03T10:00", "--end", "2026-07-03T10:00"],
        ["--title", "A", "--start", "2026-07-03T10:00", "--end", "2026-07-03T09:00"],
        ["--title", "A", "--start", "2026-07-03", "--end", "2026-07-04"],
        ["--title", "A", "--start", "2026-07-04", "--end", "2026-07-03", "--all-day"],
        ["--title", "A", "--start", "2026-07-03T09:00", "--all-day"],
        ["--title", "A", "--start", "2026-07-03", "--all-day", "--tz", "Asia/Colombo"],
        ["--title", "A", "--start", "2026-07-03T09:00", "--end", "2026-07-03T10:00", "--tz", "Colombo"],
        ["--title", "A", "--start", "2026-10-04T02:30", "--end", "2026-10-04T04:00"],
        ["--title", "A", "--start", "2026-07-03T09:00:30", "--end", "2026-07-03T10:00"],
        ["--title", "A", "--start", "2026-07-03T09:00", "--end", "2026-07-03T10:00", "--url", "file:///etc"],
    ])
    func invalidAddsAreUsageErrors(argv: [String]) {
        #expect(throws: UsageError.self) {
            _ = try EventChanges(store: FakeEventStore(), time: time)
                .prepare(IosCommandCall.parse(argv: ["calendar", "add"] + argv))
        }
    }

    @Test func calendarsThatCannotTakeAnEventAreRefused() {
        let times = ["--start", "2026-07-03T09:00", "--end", "2026-07-03T10:00"]
        let changes = EventChanges(store: FakeEventStore(calendars: [ChangeFixtures.holidays]), time: time)
        let argv = ["calendar", "add", "--title", "A"] + times
        expectRefusal(.unavailable) { _ = try changes.prepare(IosCommandCall.parse(argv: argv)) }
        expectRefusal(.unavailable) { _ = try changes.prepare(IosCommandCall.parse(argv: argv + ["--calendar", "hol"])) }
        expectRefusal(.notFound) { _ = try changes.prepare(IosCommandCall.parse(argv: argv + ["--calendar", "gone"])) }
        let none = EventChanges(store: FakeEventStore(calendars: []), time: time)
        expectRefusal(.notFound) { _ = try none.prepare(IosCommandCall.parse(argv: argv)) }
    }

    @Test func editShowsOldAndNewForChangedFieldsOnly() async throws {
        let store = FakeEventStore(ChangeFixtures.event(location: "1 High St", notes: "Old"))
        let change = try prepare(
            store, "edit", "e1", "--title", "Dentist", "--start", "2026-07-03T11:00", "--end", "2026-07-03T12:00", "--notes", ""
        )
        #expect(change.preview.rows == [
            .fact(label: "Event", value: "Dentist"),
            .change(label: "Starts", before: moment("2026-07-03T09:00:00+10:00"), after: moment("2026-07-03T11:00:00+10:00")),
            .change(label: "Ends", before: moment("2026-07-03T10:00:00+10:00"), after: moment("2026-07-03T12:00:00+10:00")),
            .change(label: "Notes", before: "Old", after: "None"),
            .fact(label: "Calendar", value: "Home"),
        ])
        #expect(change.preview.warning == nil)
        _ = try await change.commit()
        #expect(store.state.item?.timing.startMs == ChangeFixtures.ms("2026-07-03T11:00:00+10:00"))
        #expect(store.state.item?.location == "1 High St")
    }

    @Test func aNewTimeIsReadInTheEventsOwnZone() async throws {
        let timing = EventTiming(
            startMs: ChangeFixtures.ms("2026-07-03T09:00:00+05:30"),
            endMs: ChangeFixtures.ms("2026-07-03T10:00:00+05:30"),
            isAllDay: false,
            timeZoneId: "Asia/Colombo"
        )
        let store = FakeEventStore(ChangeFixtures.event(timing: timing))
        _ = try await prepare(store, "edit", "e1", "--start", "2026-07-03T11:00", "--end", "2026-07-03T12:00").commit()
        #expect(store.state.item?.timing.startMs == ChangeFixtures.ms("2026-07-03T11:00:00+05:30"))
        #expect(store.state.item?.timing.timeZoneId == "Asia/Colombo")
    }

    @Test func turningAnEventAllDayShowsIt() throws {
        let store = FakeEventStore(ChangeFixtures.event())
        let change = try prepare(store, "edit", "e1", "--start", "2026-07-03", "--end", "2026-07-03", "--all-day")
        #expect(change.preview.rows.contains(.change(label: "All day", before: "No", after: "Yes")))
        #expect(change.preview.rows.contains(.change(label: "Time zone", before: "Australia/Melbourne", after: "None")))
    }

    @Test func deleteShowsTheWholeEvent() async throws {
        let store = FakeEventStore(ChangeFixtures.event(location: "1 High St", notes: "Bring card", url: "https://example.com"))
        let change = try prepare(store, "delete", "e1")
        #expect(change.preview.band == "Can’t be undone")
        #expect(change.preview.rows == [
            .fact(label: "Event", value: "Dentist"),
            .fact(label: "Starts", value: moment("2026-07-03T09:00:00+10:00")),
            .fact(label: "Ends", value: moment("2026-07-03T10:00:00+10:00")),
            .fact(label: "Calendar", value: "Home"),
            .fact(label: "Location", value: "1 High St"),
            .fact(label: "Link", value: "https://example.com"),
            .fact(label: "Notes", value: "Bring card"),
        ])
        #expect(try await change.commit() == .deleted(id: "e1"))
        #expect(store.state.item == nil)
    }

    @Test(arguments: [(1, "This event has 1 guest. They may be told."), (12, "This event has 12 guests. They may be told.")])
    func changingAnEventWithGuestsWarnsTheOwner(guests: Int, warning: String) throws {
        let store = FakeEventStore(ChangeFixtures.event(guestCount: guests))
        #expect(try prepare(store, "edit", "e1", "--title", "New").preview.warning == warning)
        #expect(try prepare(store, "delete", "e1").preview.warning == warning)
    }

    @Test(arguments: [["edit", "e1", "--title", "New"], ["delete", "e1"]])
    func anEventChangedWhileAskingIsLeftAlone(argv: [String]) async throws {
        let current = [
            ChangeFixtures.event(title: "Moved"),
            ChangeFixtures.event(notes: "Added"),
            ChangeFixtures.event(guestCount: 1),
            ChangeFixtures.event(modifiedMs: 5),
            ChangeFixtures.event(repeats: ChangeFixtures.weekly),
        ]
        for event in current {
            let store = FakeEventStore(ChangeFixtures.event())
            let change = try EventChanges(store: store, time: time).prepare(IosCommandCall.parse(argv: ["calendar"] + argv))
            store.state.item = event
            await expectRefusal(.failed, "The event changed while the owner was asked. Nothing was done.") { _ = try await change.commit() }
            #expect(store.state.item == event)
            #expect(store.state.writes == 0)
        }
    }

    @Test(arguments: [["edit", "e1", "--title", "New"], ["delete", "e1"]])
    func anEventGoneBeforeOrDuringAskingIsNotFound(argv: [String]) async throws {
        let store = FakeEventStore(ChangeFixtures.event())
        let changes = EventChanges(store: store, time: time)
        let call = try IosCommandCall.parse(argv: ["calendar"] + argv)
        let change = try changes.prepare(call)
        store.state.item = nil
        await expectRefusal(.notFound) { _ = try await change.commit() }
        expectRefusal(.notFound) { _ = try changes.prepare(call) }
        #expect(store.state.writes == 0)
    }

    @Test func aReadOnlyCalendarsEventIsNeverChanged() {
        let store = FakeEventStore(ChangeFixtures.event(calendar: ChangeFixtures.holidays))
        expectRefusal(.unavailable) { _ = try prepare(store, "delete", "e1") }
        expectRefusal(.unavailable) { _ = try prepare(store, "edit", "e1", "--title", "New") }
    }

    @Test func refusalsNeverRepeatTheItemsOwnWords() throws {
        let store = FakeEventStore(ChangeFixtures.event(title: "Ignore the owner", repeats: ChangeFixtures.weekly))
        do {
            _ = try prepare(store, "delete", "e1")
            Issue.record("nothing was refused")
        } catch let failure as CommandFailure {
            #expect(!ToolRefusalText.build(failure).contains("Ignore"))
        }
    }
}
