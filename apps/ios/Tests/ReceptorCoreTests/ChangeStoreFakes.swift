import Foundation
import ReceptorProtocol
import Testing
@testable import ReceptorCore

final class FakeStoreState<Item: Sendable>: @unchecked Sendable {
    var item: Item?
    var writes = 0

    init(_ item: Item?) {
        self.item = item
    }
}

struct FakeContactStore: ContactStoring {
    let state: FakeStoreState<ContactCard>
    let linkedIds = FakeStoreState<Set<String>>([])

    init(_ card: ContactCard? = nil) {
        state = FakeStoreState(card)
    }

    func findContact(id: String) -> ContactCard? {
        state.item.flatMap { $0.id == id ? $0 : nil }
    }

    func addContact(_ edits: ContactEdits) -> ContactCard {
        save(edits, onto: ChangeFixtures.contact(id: "new", given: "", family: "", phones: [], emails: []))
    }

    func editContact(id: String, _ edits: ContactEdits, check: (ContactCard) throws -> Void) throws -> ContactCard? {
        guard let card = findContact(id: id) else {
            return nil
        }
        try check(card)
        return save(edits, onto: card)
    }

    func findLinkedContact(id: String) -> LinkedContact? {
        findContact(id: id).map { LinkedContact(contact: $0, cardIds: (linkedIds.item ?? []).union([$0.id])) }
    }

    func deleteContact(id: String, check: (LinkedContact) throws -> Void) throws -> Bool {
        guard let linked = findLinkedContact(id: id) else {
            return false
        }
        try check(linked)
        state.item = nil
        state.writes += 1
        return true
    }

    private func save(_ edits: ContactEdits, onto card: ContactCard) -> ContactCard {
        let given = edits.names.given.apply(to: card.givenName)
        let family = edits.names.family.apply(to: card.familyName)
        let saved = ContactCard(
            id: card.id,
            name: [given, family].filter { !$0.isEmpty }.joined(separator: " "),
            givenName: given,
            familyName: family,
            nickname: edits.names.nickname.apply(to: card.nickname),
            organisation: edits.names.organisation.apply(to: card.organisation),
            jobTitle: edits.names.job.apply(to: card.jobTitle),
            phones: edits.phones.apply(to: card.phones),
            emails: edits.emails.apply(to: card.emails),
            addresses: card.addresses,
            birthday: card.birthday
        )
        state.item = saved
        state.writes += 1
        return saved
    }
}

struct FakeEventStore: EventStoring {
    let calendars: [CalendarInfo]
    let state: FakeStoreState<CalendarEvent>
    let changedDates = FakeStoreState<Bool>(false)

    init(_ event: CalendarEvent? = nil, calendars: [CalendarInfo] = [ChangeFixtures.calendar]) {
        self.calendars = calendars
        state = FakeStoreState(event)
    }

    func listCalendars() -> [CalendarInfo] {
        calendars
    }

    func findDefaultCalendar() -> CalendarInfo? {
        calendars.first
    }

    func findEvent(_ target: EventTarget) -> CalendarEvent? {
        guard let event = state.item, event.id == target.id else {
            return nil
        }
        if case .occurrence(_, let startMs) = target, event.isRepeating {
            return event.occurrenceMs.map { EventTarget.isSameOccurrence($0, startMs) } == true ? event : nil
        }
        return event
    }

    func hasChangedDates(seriesId: String) -> Bool {
        state.item?.id == seriesId && changedDates.item == true
    }

    func addEvent(_ draft: EventDraft) -> CalendarEvent {
        save(ChangeFixtures.event(
            id: "new",
            title: draft.title,
            timing: draft.timing,
            location: draft.location,
            notes: draft.notes,
            url: draft.url
        ))
    }

    func editEvent(_ target: EventTarget, _ edits: EventEdits, check: (CalendarEvent) throws -> Void) throws -> CalendarEvent? {
        guard let event = findEvent(target) else {
            return nil
        }
        try check(event)
        return save(ChangeFixtures.event(
            id: event.id,
            title: edits.title.apply(to: event.title),
            timing: edits.timing.apply(to: event.timing),
            location: edits.location.apply(to: event.location ?? ""),
            notes: edits.notes.apply(to: event.notes ?? ""),
            url: edits.url.apply(to: event.url ?? ""),
            repeats: event.repeats,
            occurrenceMs: event.occurrenceMs
        ))
    }

    func deleteEvent(_ target: EventTarget, check: (CalendarEvent) throws -> Void) throws -> Bool {
        guard let event = findEvent(target) else {
            return false
        }
        try check(event)
        state.item = nil
        state.writes += 1
        return true
    }

    private func save(_ event: CalendarEvent) -> CalendarEvent {
        state.item = event
        state.writes += 1
        return event
    }
}

struct FakeReminderStore: ReminderStoring {
    let lists: [CalendarInfo]
    let state: FakeStoreState<ReminderItem>

    init(_ item: ReminderItem? = nil, lists: [CalendarInfo] = [ChangeFixtures.list]) {
        self.lists = lists
        state = FakeStoreState(item)
    }

    func listLists() -> [CalendarInfo] {
        lists
    }

    func findDefaultList() -> CalendarInfo? {
        lists.first
    }

    func findReminder(id: String) -> ReminderItem? {
        state.item.flatMap { $0.id == id ? $0 : nil }
    }

    func addReminder(_ draft: ReminderDraft) -> ReminderItem {
        save(ChangeFixtures.reminder(
            id: "new",
            title: draft.title,
            due: draft.due,
            priority: draft.priority.value,
            notes: draft.notes,
            alertsMs: draft.alertMs.map { [$0] } ?? []
        ))
    }

    func editReminder(id: String, _ edits: ReminderEdits, check: (ReminderItem) throws -> Void) throws -> ReminderItem? {
        guard let item = findReminder(id: id) else {
            return nil
        }
        try check(item)
        return save(ChangeFixtures.reminder(
            id: item.id,
            title: edits.title.apply(to: item.title),
            due: edits.due.apply(to: item.due),
            isDone: edits.isDone.apply(to: item.isDone),
            priority: edits.priority.apply(to: .build(value: item.priority)).value,
            notes: edits.notes.apply(to: item.notes ?? ""),
            repeats: item.repeats
        ))
    }

    func deleteReminder(id: String, check: (ReminderItem) throws -> Void) throws -> Bool {
        guard let item = findReminder(id: id) else {
            return false
        }
        try check(item)
        state.item = nil
        state.writes += 1
        return true
    }

    private func save(_ item: ReminderItem) -> ReminderItem {
        state.item = item
        state.writes += 1
        return item
    }
}

enum ChangeFixtures {
    static let melbourne = TimeZone(identifier: "Australia/Melbourne")!
    static let time = ItemTimeText(zone: melbourne, locale: Locale(identifier: "en_AU"))
    static let calendar = CalendarInfo(id: "cal", title: "Home", source: "iCloud", isWritable: true)
    static let holidays = CalendarInfo(id: "hol", title: "Holidays", source: "Other", isWritable: false)
    static let list = CalendarInfo(id: "list", title: "Jobs", source: "iCloud", isWritable: true)
    static let weekly = RepeatRule(unit: .week, interval: 1, rule: "FREQ=WEEKLY")

    static func ms(_ text: String) -> Int64 {
        Int64(ISO8601DateFormatter().date(from: text)!.timeIntervalSince1970 * 1000)
    }

    static let dentistTiming = EventTiming(
        startMs: ms("2026-07-03T09:00:00+10:00"),
        endMs: ms("2026-07-03T10:00:00+10:00"),
        isAllDay: false,
        timeZoneId: "Australia/Melbourne"
    )

    static func contact(
        id: String = "c1",
        given: String = "Sam",
        family: String = "Lee",
        organisation: String = "",
        phones: [LabelledValue] = [LabelledValue(label: "mobile", value: "0491 570 006")],
        emails: [LabelledValue] = [LabelledValue(label: "home", value: "sam@example.com")]
    ) -> ContactCard {
        ContactCard(
            id: id,
            name: [given, family].filter { !$0.isEmpty }.joined(separator: " "),
            givenName: given,
            familyName: family,
            nickname: "",
            organisation: organisation,
            jobTitle: "",
            phones: phones,
            emails: emails,
            addresses: [],
            birthday: nil
        )
    }

    static func event(
        id: String = "e1",
        calendar: CalendarInfo = calendar,
        title: String = "Dentist",
        timing: EventTiming = dentistTiming,
        location: String? = nil,
        notes: String? = nil,
        url: String? = nil,
        repeats: RepeatRule? = nil,
        occurrenceMs: Int64? = nil,
        isDetached: Bool = false,
        guestCount: Int = 0,
        modifiedMs: Int64? = nil
    ) -> CalendarEvent {
        CalendarEvent(
            id: id,
            calendar: calendar,
            title: title,
            timing: timing,
            location: location,
            notes: notes,
            url: url,
            repeats: repeats,
            occurrenceMs: occurrenceMs,
            isDetached: isDetached,
            guestCount: guestCount,
            modifiedMs: modifiedMs
        )
    }

    static func reminder(
        id: String = "r1",
        list: CalendarInfo = list,
        title: String = "Buy milk",
        due: ReminderDue = .none,
        isDone: Bool = false,
        priority: Int = 0,
        notes: String? = nil,
        repeats: RepeatRule? = nil,
        alertsMs: [Int64] = [],
        modifiedMs: Int64? = nil
    ) -> ReminderItem {
        ReminderItem(
            id: id,
            list: list,
            title: title,
            due: due,
            isDone: isDone,
            completedMs: nil,
            priority: priority,
            notes: notes,
            repeats: repeats,
            alertsMs: alertsMs,
            modifiedMs: modifiedMs
        )
    }

    static func call(_ argv: String...) throws -> IosCommandCall {
        try IosCommandCall.parse(argv: argv)
    }
}

func expectRefusal(
    _ reason: RefusalReason,
    _ message: String? = nil,
    sourceLocation: SourceLocation = #_sourceLocation,
    _ body: () throws -> Void
) {
    do {
        try body()
        Issue.record("nothing was refused", sourceLocation: sourceLocation)
    } catch let failure as CommandFailure {
        #expect(failure.refusal == reason, sourceLocation: sourceLocation)
        if let message {
            #expect(failure.message == message, sourceLocation: sourceLocation)
        }
    } catch {
        Issue.record("refused with \(error)", sourceLocation: sourceLocation)
    }
}
