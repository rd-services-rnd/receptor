import Foundation
import ReceptorProtocol
import Testing
@testable import ReceptorCore

struct EventSeriesTests {
    private static let occurrence = "2026-07-03T09:00:00+10:00"
    private let time = ChangeFixtures.time

    private func seriesStore(isDetached: Bool = false) -> FakeEventStore {
        FakeEventStore(ChangeFixtures.event(
            repeats: ChangeFixtures.weekly,
            occurrenceMs: ChangeFixtures.ms(Self.occurrence),
            isDetached: isDetached
        ))
    }

    private func prepare(_ store: FakeEventStore, _ argv: String...) throws -> PreparedChange<ChangeResult<CalendarEvent>> {
        try EventChanges(store: store, time: time).prepare(IosCommandCall.parse(argv: ["calendar"] + argv))
    }

    @Test func aRepeatingEventWithoutAScopeIsAmbiguous() {
        let store = seriesStore()
        expectRefusal(.ambiguous, "That event repeats.") { _ = try prepare(store, "delete", "e1") }
        expectRefusal(.ambiguous, "That event repeats.") { _ = try prepare(store, "edit", "e1", "--title", "New") }
        expectRefusal(.ambiguous) { _ = try prepare(seriesStore(isDetached: true), "delete", "e1") }
    }

    @Test func oneOccurrenceSaysItIsTheOnlyOne() throws {
        let rows = try prepare(seriesStore(), "delete", "e1", "--occurrence", Self.occurrence).preview.rows
        #expect(rows.contains(.fact(label: "Repeats", value: "Every week")))
        #expect(rows.contains(.fact(label: "Applies to", value: "Only this event")))
    }

    @Test func anEditSaysWhatItAppliesToThenWhatChangesThenTheRest() throws {
        let one = try prepare(seriesStore(), "edit", "e1", "--occurrence", Self.occurrence, "--title", "Check-up").preview.rows
        #expect(one.map(\.label) == ["Event", "Applies to", "Title", "Starts", "Ends", "Repeats", "Calendar"])
        let series = try prepare(seriesStore(), "edit", "e1", "--series", "--start", "08:00", "--end", "08:30").preview.rows
        #expect(series.map(\.label) == ["Event", "Applies to", "Starts", "Ends", "Repeats", "Calendar"])
    }

    @Test func theWholeSeriesSaysSo() throws {
        let rows = try prepare(seriesStore(), "delete", "e1", "--series").preview.rows
        #expect(rows.contains(.fact(label: "Applies to", value: "Every event in the series")))
    }

    @Test(arguments: [(false, "Every event in the series"), (true, "Every event except dates you’ve changed")])
    func aSeriesEditSaysWhenChangedDatesAreLeftAlone(hasChangedDates: Bool, scope: String) async throws {
        let store = seriesStore()
        store.changedDates.item = hasChangedDates
        let change = try prepare(store, "edit", "e1", "--series", "--title", "Check-up")
        #expect(change.preview.rows[1] == .fact(label: "Applies to", value: scope))
        _ = try await change.commit()
        #expect(store.state.item?.title == "Check-up")
    }

    @Test func changedDatesNeverNarrowADeleteOrOneOccurrence() throws {
        let store = seriesStore()
        store.changedDates.item = true
        let delete = try prepare(store, "delete", "e1", "--series").preview.rows
        #expect(delete.contains(.fact(label: "Applies to", value: "Every event in the series")))
        let one = try prepare(store, "edit", "e1", "--occurrence", Self.occurrence, "--title", "Check-up").preview.rows
        #expect(one[1] == .fact(label: "Applies to", value: "Only this event"))
    }

    @Test(arguments: [false, true])
    func aDateChangedOrRestoredWhileAskingStopsASeriesEdit(hadChangedDates: Bool) async throws {
        let store = seriesStore()
        store.changedDates.item = hadChangedDates
        let change = try prepare(store, "edit", "e1", "--series", "--title", "Check-up")
        store.changedDates.item = !hadChangedDates
        await expectRefusal(.failed, "The event changed while the owner was asked. Nothing was done.") {
            _ = try await change.commit()
        }
        #expect(store.state.writes == 0)
    }

    @Test func anOccurrenceThatIsNotInTheSeriesIsNotFound() {
        expectRefusal(.notFound, "That series has no event at that time.") {
            _ = try prepare(seriesStore(), "delete", "e1", "--occurrence", "2026-07-04T09:00:00+10:00")
        }
    }

    @Test(arguments: [["edit", "e1", "--title", "New"], ["delete", "e1"]], [[], ["--series"]])
    func aSeriesThatCannotBeFoundPointsToItsSingleDates(argv: [String], scope: [String]) throws {
        let changes = EventChanges(store: FakeEventStore(), time: time)
        let failure = #expect(throws: CommandFailure.self) {
            _ = try changes.prepare(IosCommandCall.parse(argv: ["calendar"] + argv + scope))
        }
        #expect(failure?.refusal == .notFound)
        #expect(failure?.message == (scope.isEmpty
            ? "No event with id e1."
            : "No series with id e1 can be changed as a whole. Nothing was done."))
        #expect(failure?.hint?.contains("one at a time with --occurrence TIME") == true)
    }

    @Test func aScopeOnAnEventThatDoesNotRepeatIsRefused() {
        let store = FakeEventStore(ChangeFixtures.event())
        expectRefusal(.failed) { _ = try prepare(store, "delete", "e1", "--series") }
        expectRefusal(.failed) { _ = try prepare(store, "delete", "e1", "--occurrence", Self.occurrence) }
    }

    @Test func aDetachedEventIsNeverTakenForItsSeries() throws {
        let store = seriesStore(isDetached: true)
        expectRefusal(.ambiguous) { _ = try prepare(store, "delete", "e1", "--series") }
        _ = try prepare(store, "delete", "e1", "--occurrence", Self.occurrence)
    }

    @Test func bothScopesOrADateForAnOccurrenceAreUsageErrors() {
        #expect(throws: UsageError.self) {
            _ = try prepare(seriesStore(), "delete", "e1", "--series", "--occurrence", Self.occurrence)
        }
        #expect(throws: UsageError.self) { _ = try prepare(seriesStore(), "delete", "e1", "--occurrence", "2026-07-03") }
    }

    @Test func aSeriesTakesANewTimeOfDayOnly() async throws {
        let store = seriesStore()
        let change = try prepare(store, "edit", "e1", "--series", "--start", "11:00", "--end", "12:30")
        #expect(change.preview.rows[2...3] == [
            .change(
                label: "Starts",
                before: time.buildClock(ChangeFixtures.ms(Self.occurrence), zoneId: nil),
                after: time.buildClock(ChangeFixtures.ms("2026-07-03T11:00:00+10:00"), zoneId: nil)
            ),
            .change(
                label: "Ends",
                before: time.buildClock(ChangeFixtures.ms("2026-07-03T10:00:00+10:00"), zoneId: nil),
                after: time.buildClock(ChangeFixtures.ms("2026-07-03T12:30:00+10:00"), zoneId: nil)
            ),
        ])
        _ = try await change.commit()
        #expect(store.state.item?.timing.startMs == ChangeFixtures.ms("2026-07-03T11:00:00+10:00"))
        #expect(throws: UsageError.self) {
            _ = try prepare(seriesStore(), "edit", "e1", "--series", "--start", "2026-07-03T11:00", "--end", "2026-07-03T12:00")
        }
        #expect(throws: UsageError.self) { _ = try prepare(seriesStore(), "edit", "e1", "--series", "--start", "11:00") }
        #expect(throws: UsageError.self) {
            _ = try prepare(seriesStore(), "edit", "e1", "--series", "--start", "11:00", "--end", "12:00", "--tz", "Asia/Colombo")
        }
        #expect(throws: UsageError.self) { _ = try prepare(seriesStore(), "edit", "e1", "--series", "--all-day") }
    }

    @Test func anOccurrenceMovedWhileAskingIsLeftAlone() async throws {
        let store = seriesStore()
        let change = try prepare(store, "delete", "e1", "--occurrence", Self.occurrence)
        store.state.item = seriesStore(isDetached: true).state.item
        await expectRefusal(.failed) { _ = try await change.commit() }
        #expect(store.state.writes == 0)
    }

    @Test(arguments: [(RepeatRule.Unit.day, 1, "Every day"), (.week, 2, "Every 2 weeks"), (.month, 0, "Every month"), (.year, 3, "Every 3 years")])
    func aRuleReadsAsPlainWords(unit: RepeatRule.Unit, interval: Int, text: String) {
        #expect(RepeatRule(unit: unit, interval: interval, rule: "").text == text)
    }
}
