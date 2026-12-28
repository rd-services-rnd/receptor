package receptor.core.changes

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.activity.ActivityItem
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditLog
import receptor.core.cli.Args
import receptor.core.cli.Call
import receptor.core.cli.Description
import receptor.core.cli.Opt
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import receptor.core.cli.UsageException
import receptor.core.policy.Redact

private const val NOUN = "contact"
private const val CONTACT = "Contact"
private const val UNNAMED = "Unnamed contact"
private const val SAVED_IN = "Saved in"
private const val CLEARS = " (\"\" clears it)"
private const val FIND_HINT = "Find ids with receptor contacts search."
private const val FIND_DETAILS = """
The id comes from 'receptor contacts search'.
"""

private fun listNameOptions(ending: String = "") = listOf(
    Opt("given", "NAME", "first name$ending"),
    Opt("family", "NAME", "last name$ending"),
    Opt("nickname", "NAME", "nickname$ending"),
    Opt("org", "NAME", "company$ending"),
    Opt("job", "TITLE", "job title$ending"),
)

private fun parseNames(args: Args, current: ContactNames): ContactNames {
    fun read(option: String, now: String) = args.opt(option)?.let { ItemText.parseLine(it, option) } ?: now
    return ContactNames(
        given = read("given", current.given), family = read("family", current.family), nickname = read("nickname", current.nickname),
        organisation = read("org", current.organisation), job = read("job", current.job),
    )
}

private fun buildName(names: ContactNames): String =
    listOf(names.given, names.family).filter { it.isNotEmpty() }.joinToString(" ").ifEmpty { names.organisation }.ifEmpty { names.nickname }.ifEmpty { UNNAMED }

private fun buildShownName(card: ContactCard): String = ItemText.toShownLine(card.name.ifEmpty { buildName(card.names) })

private fun toLines(values: List<ContactValue>): String = values.joinToString("\n") { it.toText() }

private fun requireCard(store: ContactStore, id: Long): ContactCard = store.find(id) ?: throw ChangeCheck.buildMissing(NOUN, id, FIND_HINT)

private fun buildResult(id: Long, name: String) = JsonObject(mapOf(ItemChangeCommand.ID to JsonPrimitive(id), "name" to JsonPrimitive(Redact.codes(name))))

class ContactsAdd(audit: () -> AuditLog, private val store: ContactStore) : ItemChangeCommand(audit, AuditAction.CONTACTS_ADD) {
    override val summary = "Add a contact"
    override val options = listNameOptions() + listOf(
        Opt("phone", "[LABEL:]NUMBER", "phone number, e.g. mobile:0491570006 (repeat for more)"),
        Opt("email", "[LABEL:]ADDRESS", "email address, e.g. work:sam@example.com (repeat for more)"),
    )

    override fun findActivityItem(id: Long) = ActivityItem.Contact(id)

    override fun prepare(call: Call): PreparedChange {
        requireNoPositionals(call)
        val names = parseNames(call.args, ContactNames())
        val phones = ContactEntry.listPhones(call.args, "phone")
        val emails = ContactEntry.listEmails(call.args, "email")
        if (listOf(names.given, names.family, names.organisation).all { it.isEmpty() }) throw UsageException("give at least one of --given, --family or --org")
        val account = store.findAccountForNew()
        val name = buildName(names)
        val fields = listFacts(
            CONTACT to name, "First name" to names.given, "Last name" to names.family, "Nickname" to names.nickname,
            "Company" to names.organisation, "Job title" to names.job,
            "Phone" to toLines(phones.map { it.toValue() }), "Email" to toLines(emails.map { it.toValue() }),
            SAVED_IN to ItemText.toShownLine(account.shownName),
        )
        val description = Description("Add a contact", fields, done = "Added a contact: $name", change = ItemChangeKind.ADD)
        return PreparedChange(description, name, account.toString()) {
            buildResult(store.add(ContactDraft(names, phones, emails, account)), name)
        }
    }
}

class ContactsEdit(audit: () -> AuditLog, private val store: ContactStore) : ItemChangeCommand(audit, AuditAction.CONTACTS_EDIT) {
    override val usage = "<id>"
    override val summary = "Change a contact"
    override val details = FIND_DETAILS.trim()
    override val options = listNameOptions(CLEARS) + listOf(
        Opt("add-phone", "[LABEL:]NUMBER", "phone number to add (repeat for more)"),
        Opt("remove-phone", "NUMBER", "phone number to remove, as contacts search shows it"),
        Opt("add-email", "[LABEL:]ADDRESS", "email address to add (repeat for more)"),
        Opt("remove-email", "ADDRESS", "email address to remove, as contacts search shows it"),
    )

    override fun findActivityItem(id: Long) = ActivityItem.Contact(id)

    override fun prepare(call: Call): PreparedChange {
        val id = parseId(call)
        if (options.none { call.args.opt(it.name) != null }) throw UsageException("name at least one thing to change")
        val card = requireCard(store, id)
        if (card.editableRawId == null) throw ChangeCheck.buildUnchangeable(NOUN)
        val names = parseNames(call.args, card.names)
        val phones = ValueEdit.build(card.phones, call.args.all("remove-phone"), ContactEntry.listPhones(call.args, "add-phone"), "phone number")
        val emails = ValueEdit.build(card.emails, call.args.all("remove-email"), ContactEntry.listEmails(call.args, "add-email"), "email address")
        val changes = listChanges(
            Triple("First name", card.names.given, names.given), Triple("Last name", card.names.family, names.family),
            Triple("Nickname", card.names.nickname, names.nickname), Triple("Company", card.names.organisation, names.organisation),
            Triple("Job title", card.names.job, names.job),
            Triple("Phone", toLines(card.phones), toLines(phones.after)), Triple("Email", toLines(card.emails), toLines(emails.after)),
        )
        if (changes.isEmpty()) throw ChangeCheck.buildNothingToChange(NOUN)
        if (!names.hasName()) throw UsageException("a contact needs a name or a company")
        val name = buildShownName(card)
        val description = Description("Edit a contact", listOf(CONTACT to name) + changes, done = "Edited a contact: $name", change = ItemChangeKind.EDIT)
        return PreparedChange(description, name, card.toString()) {
            store.edit(ChangeCheck.requireSame(store.find(id), card, NOUN), ContactEdits(names, phones.added, emails.added, phones.removed + emails.removed))
            buildResult(id, store.find(id)?.name ?: buildName(names))
        }
    }

    private class ValueEdit(val removed: List<ContactValue>, val added: List<ContactEntry>, val after: List<ContactValue>) {
        companion object {
            fun build(current: List<ContactValue>, removedTexts: List<String>, added: List<ContactEntry>, field: String): ValueEdit {
                val removed = removedTexts.map { text ->
                    current.firstOrNull { it.value == text }
                        ?: throw Reasons.fail(Reason.NOT_FOUND, "That contact doesn't have that $field.", "Copy it exactly from receptor contacts search.")
                }
                if (removed.any { !it.canRemove }) throw Reasons.fail(Reason.UNAVAILABLE, "That $field can't be removed on this phone.")
                val kept = current - removed.toSet()
                if (added.any { entry -> kept.any { it.value == entry.value } }) {
                    throw Reasons.fail(Reason.FAILED, "That contact already has that $field. Nothing was done.")
                }
                return ValueEdit(removed, added, kept + added.map { it.toValue() })
            }
        }
    }
}

class ContactsDelete(audit: () -> AuditLog, private val store: ContactStore) : ItemChangeCommand(audit, AuditAction.CONTACTS_DELETE) {
    override val usage = "<id>"
    override val summary = "Delete a contact"
    override val details = FIND_DETAILS.trim()

    override fun prepare(call: Call): PreparedChange {
        val id = parseId(call)
        val card = requireCard(store, id)
        val name = buildShownName(card)
        val fields = listFacts(
            CONTACT to name, "Company" to ItemText.toShownLine(card.names.organisation), "Phone" to toLines(card.phones), "Email" to toLines(card.emails),
            SAVED_IN to card.savedIn.joinToString("\n", transform = ItemText::toShownLine),
        )
        val description = Description("Delete a contact", fields, done = "Deleted a contact: $name", change = ItemChangeKind.DELETE)
        return PreparedChange(description, name, card.toString()) {
            store.delete(ChangeCheck.requireSame(store.find(id), card, NOUN))
            JsonObject(mapOf(ID to JsonPrimitive(id), DELETED to JsonPrimitive(true)))
        }
    }
}
