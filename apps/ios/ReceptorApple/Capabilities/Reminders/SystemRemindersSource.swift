import EventKit
import Foundation
import ReceptorCore

final class SystemRemindersSource: RemindersSource, @unchecked Sendable {
    private let store: EKEventStore

    init(store: EKEventStore) {
        self.store = store
    }

    static func readAccess() -> IosAccess {
        IosAccessAnswer.reminders.settle(EventStoreAccess.toAccess(EKEventStore.authorizationStatus(for: .reminder)))
    }

    func findAccess() -> IosAccess {
        Self.readAccess()
    }

    func askAccess() async -> IosAccess {
        do {
            IosAccessAnswer.reminders.record(isAllowed: try await store.requestFullAccessToReminders())
        } catch {
            AppLog.record(.iosAccessAskFailed)
        }
        return findAccess()
    }

    func listLists() -> [CalendarInfo] {
        store.calendars(for: .reminder).map(EventStoreAccess.toInfo)
    }

    func findDefaultList() -> CalendarInfo? {
        store.defaultCalendarForNewReminders().map(EventStoreAccess.toInfo)
    }

    func listReminders(listId: String?, includeDone: Bool) async -> [ReminderItem] {
        let calendars = listId.flatMap { store.calendar(withIdentifier: $0) }.map { [$0] }
        let predicate = includeDone
            ? store.predicateForReminders(in: calendars)
            : store.predicateForIncompleteReminders(withDueDateStarting: nil, ending: nil, calendars: calendars)
        return await FirstAnswer.wait { answer in
            store.fetchReminders(matching: predicate) { reminders in
                answer((reminders ?? []).map(Self.toItem))
            }
        }
    }

    func findReminder(id: String) -> ReminderItem? {
        findStored(id).map(Self.toItem)
    }

    func addReminder(_ draft: ReminderDraft) throws -> ReminderItem {
        let reminder = EKReminder(eventStore: store)
        reminder.calendar = try EventStoreAccess.requireCalendar(draft.listId, in: store)
        reminder.title = draft.title
        reminder.notes = EventStoreAccess.toStored(draft.notes)
        reminder.priority = draft.priority.value
        reminder.startDateComponents = draft.due.toParts()
        reminder.dueDateComponents = draft.due.toParts()
        if let alertMs = draft.alertMs {
            reminder.addAlarm(EKAlarm(absoluteDate: CommandTime.toDate(alertMs)))
        }
        try store.save(reminder, commit: true)
        return Self.toItem(reminder)
    }

    func editReminder(id: String, _ edits: ReminderEdits, check: (ReminderItem) throws -> Void) throws -> ReminderItem? {
        guard let reminder = findStored(id) else {
            return nil
        }
        let before = Self.toItem(reminder)
        try check(before)
        if case .set(let title) = edits.title {
            reminder.title = title
        }
        if case .set(let due) = edits.due {
            let startFollowsDue = reminder.startDateComponents == nil || reminder.startDateComponents == reminder.dueDateComponents
            reminder.dueDateComponents = due.toParts()
            if startFollowsDue {
                reminder.startDateComponents = due.toParts()
            }
            Self.apply(.build(from: before, to: due), to: reminder)
        }
        if case .set(let priority) = edits.priority {
            reminder.priority = priority.value
        }
        if case .set(let notes) = edits.notes {
            reminder.notes = EventStoreAccess.toStored(notes)
        }
        if case .set(let isDone) = edits.isDone {
            reminder.isCompleted = isDone
        }
        try store.save(reminder, commit: true)
        return Self.toItem(reminder)
    }

    func deleteReminder(id: String, check: (ReminderItem) throws -> Void) throws -> Bool {
        guard let reminder = findStored(id) else {
            return false
        }
        try check(Self.toItem(reminder))
        try store.remove(reminder, commit: true)
        return true
    }

    private func findStored(_ id: String) -> EKReminder? {
        guard let reminder = store.calendarItem(withIdentifier: id) as? EKReminder, reminder.refresh() else {
            return nil
        }
        return reminder
    }

    private static func apply(_ alert: ReminderAlertEdit, to reminder: EKReminder) {
        if let removedMs = alert.removedMs {
            for alarm in reminder.alarms ?? [] where alarm.absoluteDate.map(CommandTime.toMs) == removedMs {
                reminder.removeAlarm(alarm)
            }
        }
        if let addedMs = alert.addedMs {
            reminder.addAlarm(EKAlarm(absoluteDate: CommandTime.toDate(addedMs)))
        }
    }

    private static func toItem(_ reminder: EKReminder) -> ReminderItem {
        ReminderItem(
            id: reminder.calendarItemIdentifier,
            list: EventStoreAccess.toInfo(reminder.calendar),
            title: reminder.title ?? "",
            due: ReminderDue.build(reminder.dueDateComponents, phoneZone: .current),
            isDone: reminder.isCompleted,
            completedMs: reminder.completionDate.map(CommandTime.toMs),
            priority: reminder.priority,
            notes: reminder.notes,
            repeats: EventStoreAccess.findRepeatRule(reminder),
            alertsMs: (reminder.alarms ?? []).compactMap { $0.absoluteDate.map(CommandTime.toMs) },
            modifiedMs: reminder.lastModifiedDate.map(CommandTime.toMs)
        )
    }
}
