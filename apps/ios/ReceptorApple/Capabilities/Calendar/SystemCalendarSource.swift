import EventKit
import Foundation
import ReceptorCore

final class SystemCalendarSource: CalendarSource, @unchecked Sendable {
    private static let changedDateMark = "/RID="

    private let store: EKEventStore
    private let findNow: @Sendable () -> Date

    init(store: EKEventStore, findNow: @escaping @Sendable () -> Date = { .now }) {
        self.store = store
        self.findNow = findNow
    }

    static func readAccess() -> IosAccess {
        IosAccessAnswer.calendar.settle(EventStoreAccess.toAccess(EKEventStore.authorizationStatus(for: .event)))
    }

    func findAccess() -> IosAccess {
        Self.readAccess()
    }

    func askAccess() async -> IosAccess {
        do {
            IosAccessAnswer.calendar.record(isAllowed: try await store.requestFullAccessToEvents())
        } catch {
            AppLog.record(.iosAccessAskFailed)
        }
        return findAccess()
    }

    func listCalendars() -> [CalendarInfo] {
        store.calendars(for: .event).map(EventStoreAccess.toInfo)
    }

    func findDefaultCalendar() -> CalendarInfo? {
        store.defaultCalendarForNewEvents.map(EventStoreAccess.toInfo)
    }

    func listEvents(fromMs: Int64, toMs: Int64, calendarId: String?) -> [CalendarEvent] {
        let calendars = calendarId.flatMap { store.calendar(withIdentifier: $0) }.map { [$0] }
        let predicate = store.predicateForEvents(
            withStart: CommandTime.toDate(fromMs),
            end: CommandTime.toDate(toMs),
            calendars: calendars
        )
        return store.events(matching: predicate).map(Self.toEvent)
    }

    func findEvent(_ target: EventTarget) -> CalendarEvent? {
        findStored(target).map(Self.toEvent)
    }

    func hasChangedDates(seriesId: String) -> Bool {
        guard let series = findStored(.series(id: seriesId)) else {
            return false
        }
        return listDates(of: series, in: buildSpan(series)).contains(where: \.isDetached)
    }

    func addEvent(_ draft: EventDraft) throws -> CalendarEvent {
        let event = EKEvent(eventStore: store)
        event.calendar = try EventStoreAccess.requireCalendar(draft.calendarId, in: store)
        event.title = draft.title
        Self.apply(draft.timing, to: event)
        event.location = EventStoreAccess.toStored(draft.location)
        event.notes = EventStoreAccess.toStored(draft.notes)
        event.url = URL(string: draft.url)
        try store.save(event, span: .thisEvent, commit: true)
        return Self.toEvent(event)
    }

    func editEvent(_ target: EventTarget, _ edits: EventEdits, check: (CalendarEvent) throws -> Void) throws -> CalendarEvent? {
        guard let event = findStored(target) else {
            return nil
        }
        try check(Self.toEvent(event))
        guard case .series = target else {
            Self.apply(edits, to: event)
            try store.save(event, span: Self.toSpan(target), commit: true)
            return Self.toEvent(event)
        }
        do {
            try editSeriesKeepingOwnDates(event, edits)
        } catch {
            store.reset()
            throw error
        }
        return Self.toEvent(event)
    }

    private func editSeriesKeepingOwnDates(_ series: EKEvent, _ edits: EventEdits) throws {
        let zone = series.timeZone ?? .current
        let span = buildSpan(series)
        let before = listDates(of: series, in: span).map(Self.toEvent)
        Self.apply(edits, to: series)
        try store.save(series, span: .futureEvents, commit: false)
        let dates = listDates(of: series, in: span)
        let keep = SeriesKeep.build(before: before, after: dates.map(Self.toEvent), zone: zone)
        for restore in keep.restores {
            try restoreDate(dates[restore.index], to: restore.event)
        }
        for index in keep.returnedIndexes {
            try store.remove(dates[index], span: .thisEvent, commit: false)
        }
        let kept = listDates(of: series, in: span).map(Self.toEvent)
        try SeriesKeep.build(before: before, after: kept, zone: zone).requireKept()
        try store.commit()
    }

    private func restoreDate(_ event: EKEvent, to old: CalendarEvent) throws {
        event.title = old.title
        Self.apply(old.timing, to: event)
        event.location = old.location
        event.notes = old.notes
        event.url = old.url.flatMap(URL.init(string:))
        try store.save(event, span: .thisEvent, commit: false)
    }

    private func buildSpan(_ series: EKEvent) -> SeriesSpan {
        SeriesSpan.build(
            firstStart: series.startDate,
            lastEnd: series.recurrenceRules?.first?.recurrenceEnd?.endDate,
            now: findNow(),
            zone: series.timeZone ?? .current
        )
    }

    private func listDates(of series: EKEvent, in span: SeriesSpan) -> [EKEvent] {
        var dates: [EKEvent] = []
        var seen: Set<Date> = []
        for window in span.listWindows() {
            let predicate = store.predicateForEvents(
                withStart: window.start,
                end: window.end,
                calendars: series.calendar.map { [$0] }
            )
            for event in store.events(matching: predicate)
            where Self.isDate(event, of: series)
                && span.contains(event.occurrenceDate)
                && seen.insert(event.occurrenceDate).inserted {
                dates.append(event)
            }
        }
        return dates
    }

    private static func isDate(_ event: EKEvent, of series: EKEvent) -> Bool {
        guard let id = event.calendarItemExternalIdentifier, let seriesId = series.calendarItemExternalIdentifier else {
            return false
        }
        return id == seriesId || id.hasPrefix(seriesId + changedDateMark)
    }

    private static func apply(_ edits: EventEdits, to event: EKEvent) {
        if case .set(let title) = edits.title {
            event.title = title
        }
        if case .set(let timing) = edits.timing {
            apply(timing, to: event)
        }
        if case .set(let location) = edits.location {
            event.location = EventStoreAccess.toStored(location)
        }
        if case .set(let notes) = edits.notes {
            event.notes = EventStoreAccess.toStored(notes)
        }
        if case .set(let url) = edits.url {
            event.url = URL(string: url)
        }
    }

    func deleteEvent(_ target: EventTarget, check: (CalendarEvent) throws -> Void) throws -> Bool {
        guard let event = findStored(target) else {
            return false
        }
        try check(Self.toEvent(event))
        try store.remove(event, span: Self.toSpan(target), commit: true)
        return true
    }

    func findStored(_ target: EventTarget) -> EKEvent? {
        guard let event = findCurrent(target), event.refresh() else {
            return nil
        }
        return event
    }

    private func findCurrent(_ target: EventTarget) -> EKEvent? {
        switch target {
        case .single(let id), .series(let id):
            return store.event(withIdentifier: id)
        case .occurrence(let id, let startMs):
            let start = CommandTime.toDate(startMs)
            let span = SeriesSpan.longYearSeconds
            let predicate = store.predicateForEvents(
                withStart: start.addingTimeInterval(-span),
                end: start.addingTimeInterval(span),
                calendars: store.event(withIdentifier: id)?.calendar.map { [$0] }
            )
            return store.events(matching: predicate).first {
                $0.eventIdentifier == id && EventTarget.isSameOccurrence(CommandTime.toMs($0.occurrenceDate), startMs)
            }
        }
    }

    private static func toSpan(_ target: EventTarget) -> EKSpan {
        switch target {
        case .single, .occurrence: .thisEvent
        case .series: .futureEvents
        }
    }

    private static func apply(_ timing: EventTiming, to event: EKEvent) {
        event.isAllDay = timing.isAllDay
        event.timeZone = timing.timeZoneId.flatMap(TimeZone.init(identifier:))
        event.startDate = CommandTime.toDate(timing.startMs)
        event.endDate = CommandTime.toDate(timing.endMs)
    }

    private static func toEvent(_ event: EKEvent) -> CalendarEvent {
        let repeats = EventStoreAccess.findRepeatRule(event)
        return CalendarEvent(
            id: event.eventIdentifier ?? event.calendarItemIdentifier,
            calendar: EventStoreAccess.toInfo(event.calendar),
            title: event.title ?? "",
            timing: EventTiming(
                startMs: CommandTime.toMs(event.startDate),
                endMs: CommandTime.toMs(event.endDate),
                isAllDay: event.isAllDay,
                timeZoneId: event.timeZone?.identifier
            ),
            location: event.location,
            notes: event.notes,
            url: event.url?.absoluteString,
            repeats: repeats,
            occurrenceMs: repeats != nil || event.isDetached ? event.occurrenceDate.map(CommandTime.toMs) : nil,
            isDetached: event.isDetached,
            guestCount: event.attendees?.count ?? 0,
            modifiedMs: event.lastModifiedDate.map(CommandTime.toMs)
        )
    }
}
