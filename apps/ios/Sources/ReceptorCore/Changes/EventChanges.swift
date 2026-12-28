import Foundation

public struct EventChanges: Sendable {
    static let untitled = "Untitled event"
    private static let noun = "event"
    private static let calendarNoun = "calendar"

    private let store: any EventStoring
    private let time: ItemTimeText

    public init(store: any EventStoring, time: ItemTimeText) {
        self.store = store
        self.time = time
    }

    public func prepare(_ call: IosCommandCall) throws -> PreparedChange<ChangeResult<CalendarEvent>> {
        switch call.command.changeKind {
        case .add: try prepareAdd(call.args)
        case .edit: try prepareEdit(call)
        case .delete: try prepareDelete(call)
        case nil: throw Reasons.fail(.unavailable, "\(call.command.name) changes no event.")
        }
    }

    private func prepareAdd(_ args: ParsedArgs) throws -> PreparedChange<ChangeResult<CalendarEvent>> {
        guard let title = args.findOpt("title") else {
            throw UsageError("missing --title")
        }
        let parsedTitle = try ChangeText.parseRequiredLine(title, option: "title")
        let timing = try EventTiming.parseNew(args, phoneZone: time.zone)
        let location = try ChangeText.parseLine(args.findOpt("location") ?? "", option: "location")
        let notes = try ChangeText.parseNotes(args.findOpt("notes") ?? "", option: "notes")
        let url = try ChangeText.parseWebAddress(args.findOpt("url") ?? "", option: "url")
        let calendar = try requireCalendar(args.findOpt("calendar"))
        let draft = EventDraft(
            calendarId: calendar.id,
            title: parsedTitle,
            timing: timing,
            location: location,
            notes: notes,
            url: url
        )
        let preview = ChangePreview(
            kind: .add,
            item: buildItem(title: parsedTitle, timing: timing),
            rows: ChangeRow.listFacts(["Title": parsedTitle]) + buildTimingFacts(timing) + ChangeRow.listFacts([
                "Calendar": calendar.title,
                "Location": location,
                "Link": url,
            ]) + ChangeRow.listFacts(["Notes": notes], toShown: ChangeText.toShown)
        )
        let store = self.store
        return PreparedChange(preview: preview, items: []) {
            guard let current = store.listCalendars().first(where: { $0.id == calendar.id }) else {
                throw Self.buildNoCalendar(calendar.id)
            }
            try ChangeCheck.requireSame(current, approved: calendar, noun: Self.calendarNoun)
            return .saved(try store.addEvent(draft))
        }
    }

    private func prepareEdit(_ call: IosCommandCall) throws -> PreparedChange<ChangeResult<CalendarEvent>> {
        let args = call.args
        let title: Edited<String> = try args.edit("title", ChangeText.parseRequiredLine)
        let location: Edited<String> = try args.edit("location", ChangeText.parseLine)
        let notes: Edited<String> = try args.edit("notes", ChangeText.parseNotes)
        let url: Edited<String> = try args.edit("url", ChangeText.parseWebAddress)
        let target = try EventTarget.parse(call, phoneZone: time.zone)
        let event = try target.requireEvent(in: store)
        try ChangeCheck.requireWritable(event.calendar, noun: Self.calendarNoun)
        let isSeries = target == .series(id: target.id)
        let timing = isSeries
            ? try EventTiming.parseSeriesEdit(args, first: event.timing, phoneZone: time.zone)
            : try EventTiming.parseEdit(args, current: event.timing, phoneZone: time.zone)
        let edits = EventEdits(title: title, timing: timing, location: location, notes: notes, url: url)
        guard edits != EventEdits(title: .kept, timing: .kept, location: .kept, notes: .kept, url: .kept) else {
            throw UsageError("name at least one thing to change")
        }
        let changes = [
            ChangeRow.find("Title", before: event.title, after: title.apply(to: event.title)),
        ] + buildTimingChanges(event.timing, timing.apply(to: event.timing), isSeries: isSeries) + [
            ChangeRow.find("Location", before: event.location, after: location.apply(to: event.location ?? "")),
            ChangeRow.find("Link", before: event.url, after: url.apply(to: event.url ?? "")),
            ChangeRow.find("Notes", before: event.notes, after: notes.apply(to: event.notes ?? ""), toShown: ChangeText.toShown),
        ]
        let rows = changes.compactMap { $0 }
        let hasChangedDates = isSeries && store.hasChangedDates(seriesId: target.id)
        guard !rows.isEmpty else {
            throw ChangeCheck.buildNothingToChange(Self.noun)
        }
        let preview = ChangePreview(
            kind: .edit,
            item: buildItem(title: event.title, timing: event.timing),
            rows: ChangeRow.listEdit(
                name: Self.buildName(event) + Self.buildScope(target, keepsChangedDates: hasChangedDates),
                changes: rows,
                details: buildTimingFacts(event.timing) + Self.buildRepeats(event) + Self.buildCalendar(event)
            ),
            warning: Self.buildGuestWarning(event)
        )
        let store = self.store
        return PreparedChange(preview: preview, items: [ChangedItem(noun: Self.noun, id: event.id)]) {
            let saved = try store.editEvent(target, edits) {
                try ChangeCheck.requireSame($0, approved: event, noun: Self.noun)
                try ChangeCheck.requireSame(
                    isSeries && store.hasChangedDates(seriesId: target.id),
                    approved: hasChangedDates,
                    noun: Self.noun
                )
            }
            guard let saved else {
                throw Self.buildGone()
            }
            return .saved(saved)
        }
    }

    private func prepareDelete(_ call: IosCommandCall) throws -> PreparedChange<ChangeResult<CalendarEvent>> {
        let target = try EventTarget.parse(call, phoneZone: time.zone)
        let event = try target.requireEvent(in: store)
        try ChangeCheck.requireWritable(event.calendar, noun: Self.calendarNoun)
        let preview = ChangePreview(
            kind: .delete,
            item: buildItem(title: event.title, timing: event.timing),
            rows: Self.buildName(event) + buildTimingFacts(event.timing) + Self.buildRepeats(event)
                + Self.buildScope(target, keepsChangedDates: false) + Self.buildCalendar(event) + ChangeRow.listFacts([
                "Location": event.location,
                "Link": event.url,
            ]) + ChangeRow.listFacts(["Notes": event.notes], toShown: ChangeText.toShown),
            warning: Self.buildGuestWarning(event)
        )
        let store = self.store
        return PreparedChange(preview: preview, items: [ChangedItem(noun: Self.noun, id: event.id)]) {
            let isDeleted = try store.deleteEvent(target) {
                try ChangeCheck.requireSame($0, approved: event, noun: Self.noun)
            }
            guard isDeleted else {
                throw Self.buildGone()
            }
            return .deleted(id: event.id)
        }
    }

    private func requireCalendar(_ id: String?) throws -> CalendarInfo {
        guard let id else {
            guard let calendar = store.findDefaultCalendar() else {
                throw Reasons.fail(.notFound, "This phone has no default calendar.", hint: "Name one with --calendar ID.")
            }
            try ChangeCheck.requireWritable(calendar, noun: Self.calendarNoun)
            return calendar
        }
        guard let calendar = store.listCalendars().first(where: { $0.id == id }) else {
            throw Self.buildNoCalendar(id)
        }
        try ChangeCheck.requireWritable(calendar, noun: Self.calendarNoun)
        return calendar
    }

    private static func buildNoCalendar(_ id: String) -> CommandFailure {
        ChangeCheck.buildMissing(calendarNoun, id: id, hint: "Find ids with receptor calendar list.")
    }

    private static func buildGone() -> CommandFailure {
        Reasons.fail(.notFound, "The event is no longer there. Nothing was done.")
    }

    private static func buildGuestWarning(_ event: CalendarEvent) -> String? {
        guard event.guestCount > 0 else {
            return nil
        }
        return "This event has \(event.guestCount) \(event.guestCount == 1 ? "guest" : "guests"). They may be told."
    }

    private func buildItem(title: String, timing: EventTiming) -> String {
        "\(title.isEmpty ? Self.untitled : ChangeText.toShownLine(title)), \(time.buildDay(timing.startMs))"
    }

    private static func buildName(_ event: CalendarEvent) -> [ChangeRow] {
        ChangeRow.listFacts(["Event": event.title.isEmpty ? untitled : event.title])
    }

    private static func buildScope(_ target: EventTarget, keepsChangedDates: Bool) -> [ChangeRow] {
        let scope: String? = switch target {
        case .single: nil
        case .occurrence: "Only this event"
        case .series: keepsChangedDates ? EventTarget.everyUnchangedEvent : EventTarget.everyEvent
        }
        return ChangeRow.listFacts(["Applies to": scope])
    }

    private static func buildRepeats(_ event: CalendarEvent) -> [ChangeRow] {
        ChangeRow.listFacts(["Repeats": event.isRepeating ? event.repeats?.text ?? "Part of a series" : nil])
    }

    private static func buildCalendar(_ event: CalendarEvent) -> [ChangeRow] {
        ChangeRow.listFacts(["Calendar": event.calendar.title])
    }

    private func buildTimingFacts(_ timing: EventTiming) -> [ChangeRow] {
        ChangeRow.listFacts([
            "Starts": buildTime(timing.startMs, timing),
            "Ends": buildTime(timing.endMs, timing),
            "All day": timing.isAllDay ? "Yes" : nil,
        ])
    }

    private func buildTimingChanges(_ before: EventTiming, _ after: EventTiming, isSeries: Bool) -> [ChangeRow?] {
        if isSeries {
            return [
                ChangeRow.find("Starts", before: buildClock(before.startMs, before), after: buildClock(after.startMs, after)),
                ChangeRow.find("Ends", before: buildClock(before.endMs, before), after: buildClock(after.endMs, after)),
            ]
        }
        return [
            ChangeRow.find("Starts", before: buildTime(before.startMs, before), after: buildTime(after.startMs, after)),
            ChangeRow.find("Ends", before: buildTime(before.endMs, before), after: buildTime(after.endMs, after)),
            ChangeRow.find("All day", before: before.isAllDay ? "Yes" : "No", after: after.isAllDay ? "Yes" : "No"),
            ChangeRow.find("Time zone", before: before.timeZoneId, after: after.timeZoneId),
        ]
    }

    public func buildStart(_ event: CalendarEvent) -> String {
        buildTime(event.timing.startMs, event.timing)
    }

    private func buildTime(_ ms: Int64, _ timing: EventTiming) -> String {
        timing.isAllDay ? time.buildDay(ms) : time.buildMoment(ms, zoneId: timing.timeZoneId)
    }

    private func buildClock(_ ms: Int64, _ timing: EventTiming) -> String {
        time.buildClock(ms, zoneId: timing.timeZoneId)
    }
}

extension ParsedArgs {
    func edit(_ option: String, _ parse: (String, String) throws -> String) throws -> Edited<String> {
        guard let text = findOpt(option) else {
            return .kept
        }
        return .set(try parse(text, option))
    }
}
