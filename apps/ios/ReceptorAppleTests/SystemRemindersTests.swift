#if targetEnvironment(simulator)
import EventKit
import Foundation
@testable import Receptor
@testable import ReceptorCore
import Testing

@Suite(.serialized, .enabled(if: EKEventStore.authorizationStatus(for: .reminder) == .fullAccess))
struct SystemRemindersTests {
    @Test func aDateAloneStaysADateThroughANewTitle() throws {
        let fixture = try Fixture()
        defer { fixture.delete() }
        let day = ReminderDue.day(year: 2027, month: 1, day: 15)
        let id = try fixture.add(due: day)
        #expect(try fixture.read(id).due == day)
        let edits = ReminderEdits(title: .set("New title"), due: .kept, priority: .kept, notes: .kept, isDone: .kept)
        _ = try SystemRemindersSource(store: EKEventStore()).editReminder(id: id, edits) { _ in }
        let edited = try fixture.read(id)
        #expect(edited.title == "New title")
        #expect(edited.due == day)
        #expect(edited.alertsMs.isEmpty)
    }

    @Test func aDueTimeInTheRepeatedHourAgreesWithItsAlert() throws {
        let fixture = try Fixture()
        defer { fixture.delete() }
        let melbourne = try #require(TimeZone(identifier: "Australia/Melbourne"))
        let bothMs: [Int64] = [1_806_766_200_000, 1_806_769_800_000]
        let keptMs = bothMs.filter { ReminderDue.moment(ms: $0, timeZoneId: melbourne.identifier).isKeptInParts }
        #expect(keptMs.count == 1)
        let dueMs = try #require(keptMs.first)
        let id = try fixture.add(due: .moment(ms: dueMs, timeZoneId: melbourne.identifier))
        let item = try fixture.read(id)
        #expect(item.due.toMs(in: melbourne) == dueMs)
        #expect(item.alertsMs == [dueMs])
    }

    private struct Fixture {
        let store = EKEventStore()
        let list: EKCalendar

        init() throws {
            list = EKCalendar(for: .reminder, eventStore: store)
            list.title = "Receptor test"
            list.source = try #require(store.defaultCalendarForNewReminders()?.source)
            try store.saveCalendar(list, commit: true)
        }

        func delete() {
            do {
                try store.removeCalendar(list, commit: true)
            } catch {
                Issue.record(error)
            }
        }

        func add(due: ReminderDue) throws -> String {
            let draft = ReminderDraft(listId: list.calendarIdentifier, title: "Pay rent", due: due, priority: .none, notes: "")
            return try SystemRemindersSource(store: store).addReminder(draft).id
        }

        func read(_ id: String) throws -> ReminderItem {
            try #require(SystemRemindersSource(store: EKEventStore()).findReminder(id: id))
        }
    }
}
#endif
