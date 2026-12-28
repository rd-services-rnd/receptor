package receptor.core.items

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.changes.ContactCard
import receptor.core.changes.ContactValue
import receptor.core.changes.ItemChangeCommand.Companion.ID
import receptor.core.cli.Call
import receptor.core.cli.Command
import receptor.core.cli.Description
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import receptor.core.cli.Tier
import receptor.core.cli.UsageException
import receptor.core.Exit
import receptor.core.policy.Redact

data class ContactSummary(val id: Long, val name: String, val phones: List<String>, val emails: List<String>)

data class ContactDetails(val card: ContactCard, val addresses: List<ContactValue>, val birthday: String?)

sealed interface ContactSearch {
    data object Everyone : ContactSearch
    data class ByName(val text: String) : ContactSearch
    data class ByPhone(val number: String) : ContactSearch
    data class ByEmail(val address: String) : ContactSearch

    companion object {
        private val PHONE = Regex("""[+0-9 ()\-.]*[0-9][+0-9 ()\-.]*""")

        fun parse(text: String?): ContactSearch {
            val trimmed = text ?: return Everyone
            return when {
                '@' in trimmed -> ByEmail(trimmed)
                PHONE.matches(trimmed) -> ByPhone(trimmed)
                else -> ByName(trimmed)
            }
        }
    }
}

interface ContactReader {
    fun search(search: ContactSearch, limit: Int): List<ContactSummary>
    fun findDetails(id: Long): ContactDetails?
}

class ContactsSearch(private val reader: ContactReader) : Command() {
    override val name = "contacts search"
    override val usage = "[text]"
    override val summary = "Find contacts by name, number or email; every contact without a text"
    override val tier = Tier.READ
    override val listing = true

    override fun describe(call: Call) = Description(CONTACTS_READ, done = CONTACTS_READ)

    override suspend fun run(call: Call): Int {
        val text = call.args.positionals.joinToString(" ").trim().ifEmpty { null }
        val found = ItemPage.read(call) { reader.search(ContactSearch.parse(text), it) }
        found.emit(call) { contact ->
            JsonObject(mapOf(
                ID to JsonPrimitive(contact.id), NAME to JsonPrimitive(Redact.codes(contact.name)), PHONES to toTexts(contact.phones), EMAILS to toTexts(contact.emails),
            ))
        }
        return Exit.OK
    }
}

class ContactsGet(private val reader: ContactReader) : Command() {
    override val name = "contacts get"
    override val usage = "<id>"
    override val summary = "One contact in full"
    override val tier = Tier.READ

    override fun describe(call: Call) = Description(CONTACTS_READ, done = CONTACTS_READ)

    override suspend fun run(call: Call): Int {
        val text = call.args.positionals.singleOrNull() ?: throw UsageException("give one id")
        val details = text.toLongOrNull()?.let(reader::findDetails)
            ?: throw Reasons.fail(Reason.NOT_FOUND, "No contact with id $text.", "Find ids with receptor contacts search.")
        val card = details.card
        call.emit(buildItem(
            ID to JsonPrimitive(card.id), NAME to JsonPrimitive(Redact.codes(card.name)),
            "given" to toTextWithoutCodes(card.names.given), "family" to toTextWithoutCodes(card.names.family), "nickname" to toTextWithoutCodes(card.names.nickname),
            "org" to toTextWithoutCodes(card.names.organisation), "job" to toTextWithoutCodes(card.names.job),
            PHONES to toLabelled(card.phones), EMAILS to toLabelled(card.emails), "addresses" to toLabelled(details.addresses),
            "birthday" to toText(details.birthday),
        ))
        return Exit.OK
    }
}

private const val CONTACTS_READ = "Read contacts"
private const val NAME = "name"
private const val PHONES = "phones"
private const val EMAILS = "emails"

private fun toLabelled(values: List<ContactValue>): JsonArray? = values.takeIf { it.isNotEmpty() }?.let { shown -> toTexts(shown.map { it.copy(value = Redact.codes(it.value).orEmpty()).toText() }) }
