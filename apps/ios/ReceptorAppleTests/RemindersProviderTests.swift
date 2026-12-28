import Foundation
import ReceptorCore
import Testing
@testable import Receptor

final class FakeRemindersSource: RemindersSource, @unchecked Sendable {
    let access: FakeAccess
    let items: [ReminderItem]
    private(set) var asked: (listId: String?, includeDone: Bool)?

    init(access: FakeAccess = FakeAccess(.granted), items: [ReminderItem]) {
        self.access = access
        self.items = items
    }

    func findAccess() -> IosAccess { access.find() }
    func askAccess() async -> IosAccess { access.ask() }
    func listLists() -> [CalendarInfo] { [CalendarInfo(id: "L1", title: "Shopping", source: "iCloud", isWritable: true)] }

    func listReminders(listId: String?, includeDone: Bool) async -> [ReminderItem] {
        asked = (listId, includeDone)
        return items
    }
}

struct RemindersProviderTests {
    static func item(_ title: String, due: ReminderDue) -> ReminderItem {
        ReminderItem(
            id: title,
            list: CalendarInfo(id: "L1", title: "Shopping", source: "iCloud", isWritable: true),
            title: title,
            due: due,
            isDone: false,
            completedMs: nil,
            priority: 0,
            notes: nil,
            repeats: nil,
            alertsMs: [],
            modifiedMs: nil
        )
    }

    @Test func remindersSortByDueDateWithUndatedLast() async throws {
        let source = FakeRemindersSource(items: [Self.item("Bread", due: .none), Self.item("Milk", due: .moment(ms: 1_765_738_800_000, timeZoneId: nil))])
        let provider = RemindersProvider(source: source, environment: CapabilityFixture.buildEnvironment())

        let outcome = try await CapabilityFixture.run(provider, "reminders list --list L1 --done")

        #expect(outcome == .ok("id\tlist\ttitle\tdue\tdone\nMilk\tShopping\tMilk\t2025-12-14T19:00:00Z\tfalse\nBread\tShopping\tBread\t\tfalse\n"))
        #expect(source.asked?.listId == "L1")
        #expect(source.asked?.includeDone == true)
    }

    @Test func aDueDateAloneHasNoTimeInTextOrJson() async throws {
        let source = FakeRemindersSource(items: [Self.item("Rent", due: .day(year: 2025, month: 12, day: 15))])
        let provider = RemindersProvider(source: source, environment: CapabilityFixture.buildEnvironment())

        let text = try await CapabilityFixture.run(provider, "reminders list")
        let json = try await CapabilityFixture.run(provider, "reminders list --json")

        #expect(text == .ok("id\tlist\ttitle\tdue\tdone\nRent\tShopping\tRent\t2025-12-15\tfalse\n"))
        #expect(json == .ok("{\"id\":\"Rent\",\"list\":\"Shopping\",\"title\":\"Rent\",\"due\":\"2025-12-15\",\"done\":false}\n"))
    }

    @Test func anUnknownListIsNotFound() async throws {
        let provider = RemindersProvider(source: FakeRemindersSource(items: []), environment: CapabilityFixture.buildEnvironment())

        let outcome = try await CapabilityFixture.run(provider, "reminders list --list nope")

        #expect(outcome.output.hasPrefix("receptor: not-found: No reminder list with id nope."))
    }

    @Test func listsShowEachList() async throws {
        let provider = RemindersProvider(source: FakeRemindersSource(items: []), environment: CapabilityFixture.buildEnvironment())

        let outcome = try await CapabilityFixture.run(provider, "reminders lists --json")

        #expect(outcome == .ok("{\"id\":\"L1\",\"title\":\"Shopping\",\"source\":\"iCloud\",\"writable\":true}\n"))
    }
}
