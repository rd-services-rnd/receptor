import Foundation

public struct ContactChanges: Sendable {
    static let unnamed = "Unnamed contact"
    private static let noun = "contact"

    private let store: any ContactStoring

    public init(store: any ContactStoring) {
        self.store = store
    }

    public func prepare(_ call: IosCommandCall) throws -> PreparedChange<ChangeResult<ContactCard>> {
        switch call.command.changeKind {
        case .add: try prepareAdd(call.args)
        case .edit: try prepareEdit(id: call.positionals[0], call.args)
        case .delete: try prepareDelete(id: call.positionals[0])
        case nil: throw Reasons.fail(.unavailable, "\(call.command.name) changes no contact.")
        }
    }

    private func prepareAdd(_ args: ParsedArgs) throws -> PreparedChange<ChangeResult<ContactCard>> {
        let names = try Self.parseNames(args)
        let phones = ContactEntries(removed: [], added: try Self.listEntries(args, "phone", ContactEntry.parsePhone))
        let emails = ContactEntries(removed: [], added: try Self.listEntries(args, "email", ContactEntry.parseEmail))
        let given = names.given.apply(to: "")
        let family = names.family.apply(to: "")
        let organisation = names.organisation.apply(to: "")
        guard !(given + family + organisation).isEmpty else {
            throw UsageError("give at least one of --given, --family or --org")
        }
        let edits = ContactEdits(names: names, phones: phones, emails: emails)
        let preview = ChangePreview(
            kind: .add,
            item: Self.buildName(given: given, family: family, organisation: organisation),
            rows: ChangeRow.listFacts([
                "First name": given,
                "Last name": family,
                "Nickname": names.nickname.apply(to: ""),
                "Company": organisation,
                "Job title": names.job.apply(to: ""),
            ]) + ChangeRow.listFacts([
                "Phone": Self.toLines(phones.apply(to: [])),
                "Email": Self.toLines(emails.apply(to: [])),
            ], toShown: { $0 })
        )
        let store = self.store
        return PreparedChange(preview: preview, items: []) { .saved(try store.addContact(edits)) }
    }

    private func prepareEdit(id: String, _ args: ParsedArgs) throws -> PreparedChange<ChangeResult<ContactCard>> {
        let names = try Self.parseNames(args)
        let addedPhones = try Self.listEntries(args, "add-phone", ContactEntry.parsePhone)
        let addedEmails = try Self.listEntries(args, "add-email", ContactEntry.parseEmail)
        let removedPhones = args.listAll("remove-phone")
        let removedEmails = args.listAll("remove-email")
        guard names != .kept || !(addedPhones.isEmpty && addedEmails.isEmpty && removedPhones.isEmpty && removedEmails.isEmpty) else {
            throw UsageError("name at least one thing to change")
        }
        guard let card = try store.findContact(id: id) else {
            throw Self.buildMissing(id)
        }
        let edits = ContactEdits(
            names: names,
            phones: try Self.buildEntries(removed: removedPhones, added: addedPhones, current: card.phones, field: "phone number"),
            emails: try Self.buildEntries(removed: removedEmails, added: addedEmails, current: card.emails, field: "email address")
        )
        let given = names.given.apply(to: card.givenName)
        let family = names.family.apply(to: card.familyName)
        let nickname = names.nickname.apply(to: card.nickname)
        let organisation = names.organisation.apply(to: card.organisation)
        let rows = [
            ChangeRow.find("First name", before: card.givenName, after: given),
            ChangeRow.find("Last name", before: card.familyName, after: family),
            ChangeRow.find("Nickname", before: card.nickname, after: nickname),
            ChangeRow.find("Company", before: card.organisation, after: organisation),
            ChangeRow.find("Job title", before: card.jobTitle, after: names.job.apply(to: card.jobTitle)),
            ChangeRow.find("Phone", before: Self.toLines(card.phones), after: Self.toLines(edits.phones.apply(to: card.phones)), toShown: { $0 }),
            ChangeRow.find("Email", before: Self.toLines(card.emails), after: Self.toLines(edits.emails.apply(to: card.emails)), toShown: { $0 }),
        ].compactMap { $0 }
        guard !rows.isEmpty else {
            throw ChangeCheck.buildNothingToChange(Self.noun)
        }
        guard !(given + family + nickname + organisation).isEmpty else {
            throw UsageError("a contact needs a name or a company")
        }
        let name = Self.buildShownName(card)
        let store = self.store
        return PreparedChange(preview: ChangePreview(
            kind: .edit,
            item: name,
            rows: ChangeRow.listEdit(name: [.fact(label: "Contact", value: name)], changes: rows, details: [])
        ), items: [ChangedItem(noun: Self.noun, id: card.id)]) {
            let saved = try store.editContact(id: id, edits) {
                try ChangeCheck.requireSame($0, approved: card, noun: Self.noun)
            }
            guard let saved else {
                throw Self.buildGone()
            }
            return .saved(saved)
        }
    }

    private func prepareDelete(id: String) throws -> PreparedChange<ChangeResult<ContactCard>> {
        guard let linked = try store.findLinkedContact(id: id) else {
            throw Self.buildMissing(id)
        }
        let card = linked.contact
        let name = Self.buildShownName(card)
        let preview = ChangePreview(
            kind: .delete,
            item: name,
            rows: ChangeRow.listFacts([
                "Contact": name,
                "Nickname": card.nickname,
                "Company": card.organisation,
                "Job title": card.jobTitle,
            ]) + ChangeRow.listFacts([
                "Phone": Self.toLines(card.phones),
                "Email": Self.toLines(card.emails),
                "Address": Self.toLines(card.addresses),
                "Birthday": card.birthday,
            ], toShown: { $0 }),
            warning: Self.buildDeleteWarning(cardCount: linked.cardIds.count)
        )
        let store = self.store
        let items = linked.cardIds.union([card.id]).map { ChangedItem(noun: Self.noun, id: $0) }
        return PreparedChange(preview: preview, items: Set(items)) {
            let isDeleted = try store.deleteContact(id: id) {
                try ChangeCheck.requireSame($0, approved: linked, noun: Self.noun)
            }
            guard isDeleted else {
                throw Self.buildGone()
            }
            return .deleted(id: id)
        }
    }

    private static func buildDeleteWarning(cardCount: Int) -> String {
        let deleted = cardCount > 1 ? "\(cardCount) linked cards" : "the whole contact"
        return "Deletes \(deleted), with anything not shown here, such as a photo or notes."
    }

    private static func buildMissing(_ id: String) -> CommandFailure {
        ChangeCheck.buildMissing(noun, id: id, hint: "Find ids with receptor contacts search.")
    }

    private static func buildGone() -> CommandFailure {
        Reasons.fail(.notFound, "The contact is no longer there. Nothing was done.")
    }

    private static func parseNames(_ args: ParsedArgs) throws -> ContactNames {
        ContactNames(
            given: try args.edit("given", ChangeText.parseLine),
            family: try args.edit("family", ChangeText.parseLine),
            nickname: try args.edit("nickname", ChangeText.parseLine),
            organisation: try args.edit("org", ChangeText.parseLine),
            job: try args.edit("job", ChangeText.parseLine)
        )
    }

    private static func listEntries(
        _ args: ParsedArgs,
        _ option: String,
        _ parse: (String, String) throws -> ContactEntry
    ) throws -> [ContactEntry] {
        let texts = args.listAll(option)
        guard texts.count <= ContactEntry.maxEntries else {
            throw UsageError("--\(option) can be given at most \(ContactEntry.maxEntries) times")
        }
        let entries = try texts.map { try parse($0, option) }
        guard Set(entries.map(\.value)).count == entries.count else {
            throw UsageError("--\(option) names the same value twice")
        }
        return entries
    }

    private static func buildEntries(
        removed: [String],
        added: [ContactEntry],
        current: [LabelledValue],
        field: String
    ) throws -> ContactEntries {
        for value in removed {
            let matches = current.filter { $0.value == value }
            guard !matches.isEmpty else {
                throw Reasons.fail(.notFound, "That contact doesn't have that \(field).", hint: "Copy it exactly from receptor contacts search.")
            }
            guard matches.count == 1 else {
                throw Reasons.fail(.ambiguous, "That contact has that \(field) more than once. Nothing was done.")
            }
        }
        let kept = current.map(\.value).filter { !removed.contains($0) }
        guard !added.contains(where: { kept.contains($0.value) }) else {
            throw Reasons.fail(.failed, "That contact already has that \(field). Nothing was done.")
        }
        return ContactEntries(removed: removed, added: added)
    }

    private static func buildShownName(_ card: ContactCard) -> String {
        card.name.isEmpty
            ? buildName(given: "", family: "", organisation: card.organisation)
            : ChangeText.toShownLine(card.name)
    }

    private static func buildName(given: String, family: String, organisation: String) -> String {
        let name = [given, family].filter { !$0.isEmpty }.joined(separator: " ")
        let shown = name.isEmpty ? organisation : name
        return shown.isEmpty ? unnamed : ChangeText.toShownLine(shown)
    }

    private static func toLines(_ values: [LabelledValue]) -> String {
        values.map { RequestText.toVisibleLine($0.toText()) }.joined(separator: "\n")
    }
}
