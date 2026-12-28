import Foundation
import ReceptorCore
@testable import Receptor

final class FakeItem<Item: Sendable>: @unchecked Sendable {
    private let lock = NSLock()
    private var stored: Item?
    private var writes = 0

    init(_ item: Item?) {
        stored = item
    }

    var item: Item? {
        lock.withLock { stored }
    }

    var writeCount: Int {
        lock.withLock { writes }
    }

    func replace(_ item: Item?) {
        lock.withLock { stored = item }
    }

    func write(_ item: Item?) {
        lock.withLock {
            stored = item
            writes += 1
        }
    }
}

extension FakeContactsSource {
    func findContact(id: String) throws -> ContactCard? {
        cards.first { $0.id == id }
    }

    func addContact(_ edits: ContactEdits) throws -> ContactCard {
        throw Reasons.fail(.failed, "This fake adds no contact.")
    }

    func editContact(id: String, _ edits: ContactEdits, check: (ContactCard) throws -> Void) throws -> ContactCard? {
        throw Reasons.fail(.failed, "This fake edits no contact.")
    }

    func findLinkedContact(id: String) throws -> LinkedContact? {
        try findContact(id: id).map { LinkedContact(contact: $0, cardIds: [$0.id]) }
    }

    func deleteContact(id: String, check: (LinkedContact) throws -> Void) throws -> Bool {
        guard let linked = try findLinkedContact(id: id) else {
            return false
        }
        try check(linked)
        return true
    }
}

extension FakeCalendarSource {
    func findDefaultCalendar() -> CalendarInfo? {
        calendars.first
    }

    func findEvent(_ target: EventTarget) -> CalendarEvent? {
        guard case .single(let id) = target else {
            return nil
        }
        return stored.item.flatMap { $0.id == id ? $0 : nil }
    }

    func hasChangedDates(seriesId: String) -> Bool {
        false
    }

    func addEvent(_ draft: EventDraft) throws -> CalendarEvent {
        let event = CalendarEvent(
            id: "E2",
            calendar: calendars[0],
            title: draft.title,
            timing: draft.timing,
            location: draft.location,
            notes: draft.notes,
            url: draft.url,
            repeats: nil,
            occurrenceMs: nil,
            isDetached: false,
            guestCount: 0,
            modifiedMs: nil
        )
        stored.write(event)
        return event
    }

    func editEvent(_ target: EventTarget, _ edits: EventEdits, check: (CalendarEvent) throws -> Void) throws -> CalendarEvent? {
        throw Reasons.fail(.failed, "This fake edits no event.")
    }

    func deleteEvent(_ target: EventTarget, check: (CalendarEvent) throws -> Void) throws -> Bool {
        guard let event = findEvent(target) else {
            return false
        }
        try check(event)
        stored.write(nil)
        return true
    }
}

extension FakeRemindersSource {
    func findDefaultList() -> CalendarInfo? {
        listLists().first
    }

    func findReminder(id: String) -> ReminderItem? {
        items.first { $0.id == id }
    }

    func addReminder(_ draft: ReminderDraft) throws -> ReminderItem {
        throw Reasons.fail(.failed, "This fake adds no reminder.")
    }

    func editReminder(id: String, _ edits: ReminderEdits, check: (ReminderItem) throws -> Void) throws -> ReminderItem? {
        throw Reasons.fail(.failed, "This fake edits no reminder.")
    }

    func deleteReminder(id: String, check: (ReminderItem) throws -> Void) throws -> Bool {
        throw Reasons.fail(.failed, "This fake deletes no reminder.")
    }
}
