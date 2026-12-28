import Foundation

public struct ReminderChanges: Sendable {
    static let untitled = "Untitled reminder"
    static let whenDue = "When it’s due"
    private static let noun = "reminder"
    private static let listNoun = "reminder list"

    private let store: any ReminderStoring
    private let time: ItemTimeText

    public init(store: any ReminderStoring, time: ItemTimeText) {
        self.store = store
        self.time = time
    }

    public func prepare(_ call: IosCommandCall) throws -> PreparedChange<ChangeResult<ReminderItem>> {
        if call.command == .remindersComplete {
            return try prepareComplete(id: call.positionals[0])
        }
        return switch call.command.changeKind {
        case .add: try prepareAdd(call.args)
        case .edit: try prepareEdit(id: call.positionals[0], call.args)
        case .delete: try prepareDelete(id: call.positionals[0])
        case nil: throw Reasons.fail(.unavailable, "\(call.command.name) changes no reminder.")
        }
    }

    private func prepareAdd(_ args: ParsedArgs) throws -> PreparedChange<ChangeResult<ReminderItem>> {
        guard let title = args.findOpt("title") else {
            throw UsageError("missing --title")
        }
        let draftTitle = try ChangeText.parseRequiredLine(title, option: "title")
        let due = try parseDue(args.findOpt("due") ?? "")
        let priority = try args.findOpt("priority").map { try ReminderPriority.parse($0, option: "priority") } ?? .none
        let notes = try ChangeText.parseNotes(args.findOpt("notes") ?? "", option: "notes")
        let list = try requireList(args.findOpt("list"))
        let draft = ReminderDraft(listId: list.id, title: draftTitle, due: due, priority: priority, notes: notes)
        let preview = ChangePreview(kind: .add, item: ChangeText.toShownLine(draftTitle), rows: ChangeRow.listFacts([
            "Title": draftTitle,
            "List": list.title,
            "Due": buildDue(due),
            "Alert": due.alertMs == nil ? nil : Self.whenDue,
            "Priority": priority == .none ? nil : priority.label,
        ]) + ChangeRow.listFacts(["Notes": notes], toShown: ChangeText.toShown))
        let store = self.store
        return PreparedChange(preview: preview, items: []) {
            guard let current = store.listLists().first(where: { $0.id == list.id }) else {
                throw Self.buildNoList(list.id)
            }
            try ChangeCheck.requireSame(current, approved: list, noun: Self.listNoun)
            return .saved(try store.addReminder(draft))
        }
    }

    private func prepareEdit(id: String, _ args: ParsedArgs) throws -> PreparedChange<ChangeResult<ReminderItem>> {
        let title: Edited<String> = try args.edit("title", ChangeText.parseRequiredLine)
        let due: Edited<ReminderDue> = try args.findOpt("due").map { .set(try parseDue($0)) } ?? .kept
        let priority: Edited<ReminderPriority> = try args.findOpt("priority").map {
            .set(try ReminderPriority.parse($0, option: "priority"))
        } ?? .kept
        let notes: Edited<String> = try args.edit("notes", ChangeText.parseNotes)
        let edits = ReminderEdits(title: title, due: due, priority: priority, notes: notes, isDone: .kept)
        guard edits != ReminderEdits(title: .kept, due: .kept, priority: .kept, notes: .kept, isDone: .kept) else {
            throw UsageError("name at least one thing to change")
        }
        let item = try requireReminder(id)
        guard item.repeats == nil || due != .set(.none) else {
            throw Reasons.fail(.failed, "A repeating reminder needs a due date. Nothing was done.")
        }
        let nextDue = due.apply(to: item.due)
        let rows = [
            ChangeRow.find("Title", before: item.title, after: title.apply(to: item.title)),
            ChangeRow.find("Due", before: buildDue(item.due), after: buildDue(nextDue)),
            due == .kept ? nil : ChangeRow.find(
                "Alert",
                before: item.hasAlertWhenDue ? Self.whenDue : nil,
                after: nextDue.alertMs == nil ? nil : Self.whenDue
            ),
            ChangeRow.find(
                "Priority",
                before: ReminderPriority.build(value: item.priority).label,
                after: priority.apply(to: .build(value: item.priority)).label
            ),
            ChangeRow.find("Notes", before: item.notes, after: notes.apply(to: item.notes ?? ""), toShown: ChangeText.toShown),
        ].compactMap { $0 }
        return try buildEdit(item, edits, rows: rows)
    }

    private func prepareComplete(id: String) throws -> PreparedChange<ChangeResult<ReminderItem>> {
        let item = try requireReminder(id)
        guard !item.isDone else {
            throw Reasons.fail(.failed, "That reminder is already done. Nothing was done.")
        }
        let edits = ReminderEdits(title: .kept, due: .kept, priority: .kept, notes: .kept, isDone: .set(true))
        return try buildEdit(item, edits, rows: [.change(label: "Done", before: "No", after: "Yes")])
    }

    private func buildEdit(
        _ item: ReminderItem,
        _ edits: ReminderEdits,
        rows: [ChangeRow]
    ) throws -> PreparedChange<ChangeResult<ReminderItem>> {
        guard !rows.isEmpty else {
            throw ChangeCheck.buildNothingToChange(Self.noun)
        }
        let preview = ChangePreview(kind: .edit, item: buildItemName(item), rows: ChangeRow.listEdit(
            name: buildName(item),
            changes: rows,
            details: buildDetails(item)
        ))
        let store = self.store
        return PreparedChange(preview: preview, items: [ChangedItem(noun: Self.noun, id: item.id)]) {
            let saved = try store.editReminder(id: item.id, edits) {
                try ChangeCheck.requireSame($0, approved: item, noun: Self.noun)
            }
            guard let saved else {
                throw Self.buildGone()
            }
            return .saved(saved)
        }
    }

    private func prepareDelete(id: String) throws -> PreparedChange<ChangeResult<ReminderItem>> {
        let item = try requireReminder(id)
        let rows = listFacts(item)
        let store = self.store
        return PreparedChange(preview: ChangePreview(kind: .delete, item: buildItemName(item), rows: rows), items: [ChangedItem(noun: Self.noun, id: item.id)]) {
            let isDeleted = try store.deleteReminder(id: item.id) {
                try ChangeCheck.requireSame($0, approved: item, noun: Self.noun)
            }
            guard isDeleted else {
                throw Self.buildGone()
            }
            return .deleted(id: item.id)
        }
    }

    private func requireReminder(_ id: String) throws -> ReminderItem {
        guard let item = store.findReminder(id: id) else {
            throw ChangeCheck.buildMissing(Self.noun, id: id, hint: "Find ids with receptor reminders list.")
        }
        try ChangeCheck.requireWritable(item.list, noun: Self.listNoun)
        return item
    }

    private func requireList(_ id: String?) throws -> CalendarInfo {
        guard let id else {
            guard let list = store.findDefaultList() else {
                throw Reasons.fail(.notFound, "This phone has no default reminder list.", hint: "Name one with --list ID.")
            }
            try ChangeCheck.requireWritable(list, noun: Self.listNoun)
            return list
        }
        guard let list = store.listLists().first(where: { $0.id == id }) else {
            throw Self.buildNoList(id)
        }
        try ChangeCheck.requireWritable(list, noun: Self.listNoun)
        return list
    }

    private static func buildNoList(_ id: String) -> CommandFailure {
        ChangeCheck.buildMissing(listNoun, id: id, hint: "Find ids with receptor reminders lists.")
    }

    private static func buildGone() -> CommandFailure {
        Reasons.fail(.notFound, "The reminder is no longer there. Nothing was done.")
    }

    private func parseDue(_ text: String) throws -> ReminderDue {
        guard !text.isEmpty else {
            return .none
        }
        switch try WrittenTime.parse(text, option: "due", zone: time.zone) {
        case .day(let day):
            return .day(year: day.year, month: day.month, day: day.day)
        case .moment(let ms):
            guard ms.isMultiple(of: EventTiming.msPerMinute) else {
                throw UsageError("--due is set to the minute, so leave out the seconds")
            }
            let due = ReminderDue.moment(ms: ms, timeZoneId: time.zone.identifier)
            guard due.isKeptInParts else {
                throw UsageError(
                    "--due happens twice when the clocks change in \(time.zone.identifier), "
                        + "and a reminder can't keep the one you gave. Use the other offset, or another time"
                )
            }
            return due
        }
    }

    private func buildItemName(_ item: ReminderItem) -> String {
        item.title.isEmpty ? Self.untitled : ChangeText.toShownLine(item.title)
    }

    public func listFacts(_ item: ReminderItem) -> [ChangeRow] {
        buildName(item) + buildDetails(item) + ChangeRow.listFacts([
            "Priority": item.priority == 0 ? nil : ReminderPriority.build(value: item.priority).label,
            "Done": item.isDone ? "Yes" : nil,
        ]) + ChangeRow.listFacts(["Notes": item.notes], toShown: ChangeText.toShown)
    }

    private func buildName(_ item: ReminderItem) -> [ChangeRow] {
        ChangeRow.listFacts(["Reminder": item.title.isEmpty ? Self.untitled : item.title])
    }

    private func buildDetails(_ item: ReminderItem) -> [ChangeRow] {
        ChangeRow.listFacts([
            "List": item.list.title,
            "Due": buildDue(item.due),
            "Repeats": item.repeats?.text,
        ])
    }

    private func buildDue(_ due: ReminderDue) -> String? {
        switch due {
        case .none: nil
        case .day: due.toMs(in: time.zone).map(time.buildDay)
        case .moment(let ms, let timeZoneId): time.buildMoment(ms, zoneId: timeZoneId)
        }
    }
}
