import Foundation
import ReceptorProtocol
import Testing
@testable import ReceptorCore

struct ReminderChangesTests {
    private static let nineMs = ChangeFixtures.ms("2026-07-03T09:00:00+10:00")
    private static let nine = ReminderDue.moment(ms: nineMs, timeZoneId: "Australia/Melbourne")
    private let time = ChangeFixtures.time

    private func prepare(_ store: FakeReminderStore, _ argv: String...) throws -> PreparedChange<ChangeResult<ReminderItem>> {
        try ReminderChanges(store: store, time: time).prepare(IosCommandCall.parse(argv: ["reminders"] + argv))
    }

    @Test func addShowsEveryValueThenWritesThem() async throws {
        let store = FakeReminderStore()
        let change = try prepare(
            store, "add", "--title", "Buy milk", "--due", "2026-07-03T09:00", "--priority", "high", "--notes", "Two litres"
        )
        #expect(change.preview == ChangePreview(kind: .add, item: "Buy milk", rows: [
            .fact(label: "Title", value: "Buy milk"),
            .fact(label: "List", value: "Jobs"),
            .fact(label: "Due", value: time.buildMoment(Self.nineMs, zoneId: nil)),
            .fact(label: "Alert", value: "When it’s due"),
            .fact(label: "Priority", value: "High"),
            .fact(label: "Notes", value: "Two litres"),
        ]))
        _ = try await change.commit()
        #expect(store.state.item?.due == Self.nine)
        #expect(store.state.item?.alertsMs == [Self.nineMs])
        #expect(store.state.item?.priority == 1)
    }

    @Test func aDateAloneIsDueThatDayWithNoAlert() async throws {
        let store = FakeReminderStore()
        let change = try prepare(store, "add", "--title", "Pay rent", "--due", "2026-10-04")
        #expect(change.preview.rows.count == 3)
        _ = try await change.commit()
        #expect(store.state.item?.due == .day(year: 2026, month: 10, day: 4))
        #expect(store.state.item?.alertsMs.isEmpty == true)
    }

    @Test func aDueDateAloneReadsAsADateAndADueTimeAsATime() {
        let format = { (ms: Int64) in "at \(ms)" }
        #expect(ReminderDue.day(year: 2026, month: 7, day: 3).buildText(formatMoment: format) == "2026-07-03")
        #expect(Self.nine.buildText(formatMoment: format) == "at \(Self.nineMs)")
        #expect(ReminderDue.none.buildText(formatMoment: format) == nil)
    }

    @Test func aNewTitleLeavesADueDateWithoutATime() async throws {
        let day = ReminderDue.day(year: 2026, month: 10, day: 4)
        let store = FakeReminderStore(ChangeFixtures.reminder(due: day))
        let change = try prepare(store, "edit", "r1", "--title", "Pay rent")
        #expect(change.preview.rows.map(\.label) == ["Reminder", "Title", "List", "Due"])
        _ = try await change.commit()
        #expect(store.state.item?.title == "Pay rent")
        #expect(store.state.item?.due == day)
        #expect(store.state.item?.alertsMs.isEmpty == true)
    }

    @Test func editShowsOldAndNewForChangedFieldsOnly() async throws {
        let store = FakeReminderStore(ChangeFixtures.reminder(due: .day(year: 2026, month: 7, day: 3), priority: 9, notes: "Old"))
        let change = try prepare(store, "edit", "r1", "--title", "Buy oat milk", "--due", "2026-07-03T09:00", "--priority", "none")
        #expect(change.preview.rows == [
            .fact(label: "Reminder", value: "Buy milk"),
            .change(label: "Title", before: "Buy milk", after: "Buy oat milk"),
            .change(label: "Due", before: time.buildDay(Self.nineMs), after: time.buildMoment(Self.nineMs, zoneId: nil)),
            .change(label: "Alert", before: "None", after: "When it’s due"),
            .change(label: "Priority", before: "Low", after: "None"),
            .fact(label: "List", value: "Jobs"),
        ])
        _ = try await change.commit()
        #expect(store.state.item?.notes == "Old")
    }

    @Test func completeMarksItDoneOnce() async throws {
        let store = FakeReminderStore(ChangeFixtures.reminder(repeats: ChangeFixtures.weekly))
        let change = try prepare(store, "complete", "r1")
        #expect(change.preview.rows == [
            .fact(label: "Reminder", value: "Buy milk"),
            .change(label: "Done", before: "No", after: "Yes"),
            .fact(label: "List", value: "Jobs"),
            .fact(label: "Repeats", value: "Every week"),
        ])
        _ = try await change.commit()
        #expect(store.state.item?.isDone == true)
        expectRefusal(.failed, "That reminder is already done. Nothing was done.") { _ = try prepare(store, "complete", "r1") }
    }

    @Test func deleteShowsTheWholeReminder() async throws {
        let store = FakeReminderStore(ChangeFixtures.reminder(title: "", isDone: true, priority: 5, notes: "Two litres"))
        let change = try prepare(store, "delete", "r1")
        #expect(change.preview.item == "Untitled reminder")
        #expect(change.preview.band == "Can’t be undone")
        #expect(change.preview.rows == [
            .fact(label: "Reminder", value: "Untitled reminder"),
            .fact(label: "List", value: "Jobs"),
            .fact(label: "Priority", value: "Medium"),
            .fact(label: "Done", value: "Yes"),
            .fact(label: "Notes", value: "Two litres"),
        ])
        #expect(try await change.commit() == .deleted(id: "r1"))
    }

    @Test(arguments: [["edit", "r1", "--title", "New"], ["complete", "r1"], ["delete", "r1"]])
    func aReminderChangedOrGoneWhileAskingIsLeftAlone(argv: [String]) async throws {
        let store = FakeReminderStore(ChangeFixtures.reminder())
        let changes = ReminderChanges(store: store, time: time)
        let call = try IosCommandCall.parse(argv: ["reminders"] + argv)
        let change = try changes.prepare(call)
        store.state.item = ChangeFixtures.reminder(modifiedMs: 1)
        await expectRefusal(.failed, "The reminder changed while the owner was asked. Nothing was done.") { _ = try await change.commit() }
        store.state.item = nil
        await expectRefusal(.notFound) { _ = try await change.commit() }
        expectRefusal(.notFound) { _ = try changes.prepare(call) }
        #expect(store.state.writes == 0)
    }

    @Test func aRepeatingReminderKeepsItsDueDate() {
        let store = FakeReminderStore(ChangeFixtures.reminder(due: Self.nine, repeats: ChangeFixtures.weekly))
        expectRefusal(.failed) { _ = try prepare(store, "edit", "r1", "--due", "") }
    }

    @Test func listsThatCannotTakeAReminderAreRefused() {
        let shared = CalendarInfo(id: "ro", title: "Shared", source: "", isWritable: false)
        let store = FakeReminderStore(ChangeFixtures.reminder(list: shared), lists: [shared])
        expectRefusal(.unavailable) { _ = try prepare(store, "add", "--title", "A") }
        expectRefusal(.unavailable) { _ = try prepare(store, "complete", "r1") }
        expectRefusal(.notFound) { _ = try prepare(store, "add", "--title", "A", "--list", "gone") }
        expectRefusal(.notFound) { _ = try prepare(FakeReminderStore(lists: []), "add", "--title", "A") }
    }

    @Test(arguments: [
        ["add"], ["add", "--title", ""], ["add", "--title", "A", "--due", "soon"], ["add", "--title", "A", "--due", "2026-10-04T02:30"],
        ["add", "--title", "A", "--due", "2026-07-03T09:00:01"], ["add", "--title", "A", "--priority", "urgent"],
        ["edit", "r1"], ["edit", "r1", "--title", ""],
    ])
    func invalidInputIsAUsageError(argv: [String]) {
        #expect(throws: UsageError.self) {
            _ = try ReminderChanges(store: FakeReminderStore(ChangeFixtures.reminder()), time: time)
                .prepare(IosCommandCall.parse(argv: ["reminders"] + argv))
        }
    }

    @Test func aDueDateSurvivesTheTripThroughItsParts() {
        let dues: [ReminderDue] = [.none, .day(year: 2026, month: 10, day: 4), Self.nine]
        for due in dues {
            #expect(ReminderDue.build(due.toParts(), phoneZone: ChangeFixtures.melbourne) == due)
        }
    }

    @Test func aDueTimeThatHappensTwiceIsTakenOnlyWhereItsAlertAgrees() async throws {
        var refusals: [String] = []
        for due in ["2027-04-04T02:30:00+11:00", "2027-04-04T02:30:00+10:00"] {
            let store = FakeReminderStore()
            do {
                _ = try await prepare(store, "add", "--title", "Check the clock", "--due", due).commit()
                let item = try #require(store.state.item)
                let readBack = ReminderDue.build(item.due.toParts(), phoneZone: ChangeFixtures.melbourne)
                #expect(item.alertsMs == [ChangeFixtures.ms(due)])
                #expect(readBack.toMs(in: ChangeFixtures.melbourne) == ChangeFixtures.ms(due))
            } catch let error as UsageError {
                refusals.append(error.message)
                #expect(store.state.writes == 0)
            }
        }
        #expect(refusals.count == 1)
        #expect(refusals.first?.contains("Use the other offset") == true)
    }

    @Test func aDueTimeThatHappensTwiceSuggestsTheOffsetAReminderKeeps() async throws {
        let store = FakeReminderStore()
        let refusal = try #require(throws: UsageError.self) {
            _ = try prepare(store, "add", "--title", "Check the clock", "--due", "2027-04-04T02:30")
        }
        #expect(refusal.message.hasSuffix("Add an offset such as +11:00"))
        _ = try await prepare(store, "add", "--title", "Check the clock", "--due", "2027-04-04T02:30+11:00").commit()
        #expect(store.state.item?.alertsMs == [ChangeFixtures.ms("2027-04-04T02:30:00+11:00")])
    }

    @Test(arguments: ["2027-04-04T01:30:00+11:00", "2027-04-04T03:30:00+10:00"])
    func aDueTimeBesideTheRepeatedHourIsKept(due: String) async throws {
        let store = FakeReminderStore()
        _ = try await prepare(store, "add", "--title", "Check the clock", "--due", due).commit()
        #expect(store.state.item?.alertsMs == [ChangeFixtures.ms(due)])
    }

    @Test func movingADueTimeMovesItsOwnAlertOnly() {
        let before = ChangeFixtures.reminder(due: Self.nine, alertsMs: [Self.nineMs, 5])
        let later = ReminderDue.moment(ms: Self.nineMs + 60_000, timeZoneId: nil)
        #expect(ReminderAlertEdit.build(from: before, to: later) == ReminderAlertEdit(removedMs: Self.nineMs, addedMs: Self.nineMs + 60_000))
        #expect(ReminderAlertEdit.build(from: before, to: .none) == ReminderAlertEdit(removedMs: Self.nineMs, addedMs: nil))
    }
}
