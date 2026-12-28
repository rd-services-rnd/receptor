package app.receptor.broker.changes

import android.content.ContentResolver
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.PhoneLookup
import app.receptor.broker.BrokerApp
import receptor.core.changes.ContactValue
import receptor.core.items.ContactDetails
import receptor.core.items.ContactReader
import receptor.core.items.ContactSearch
import receptor.core.items.ContactSummary

internal class AndroidContactReader(private val app: BrokerApp, private val store: AndroidContactStore) : ContactReader {
    private val resolver: ContentResolver get() = app.contentResolver

    private class Name(val id: Long, val text: String)

    override fun search(search: ContactSearch, limit: Int): List<ContactSummary> {
        ItemStoreAccess.CONTACTS.requireReadable(app)
        val names = when (search) {
            ContactSearch.Everyone -> listNames(Contacts.CONTENT_URI, Contacts._ID, limit)
            is ContactSearch.ByName -> listNames(Uri.withAppendedPath(Contacts.CONTENT_FILTER_URI, Uri.encode(search.text)), Contacts._ID, limit)
            is ContactSearch.ByPhone -> listNames(Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(search.number)), PhoneLookup.CONTACT_ID, limit)
            is ContactSearch.ByEmail -> listNames(Uri.withAppendedPath(Email.CONTENT_LOOKUP_URI, Uri.encode(search.address)), Email.CONTACT_ID, limit)
        }
        val values = names.map { it.id }.chunked(IDS_PER_QUERY).flatMap(::listValues).groupBy({ it.first }, { it.second })
        return names.map { name ->
            val own = values[name.id].orEmpty()
            ContactSummary(name.id, name.text, own.filter { it.first == Phone.CONTENT_ITEM_TYPE }.map { it.second }.distinct(), own.filter { it.first == Email.CONTENT_ITEM_TYPE }.map { it.second }.distinct())
        }
    }

    override fun findDetails(id: Long): ContactDetails? {
        ItemStoreAccess.CONTACTS.requireReadable(app)
        val card = store.readCard(id) ?: return null
        return ContactDetails(card, listAddresses(id), findBirthday(id))
    }

    private fun listNames(uri: Uri, idColumn: String, limit: Int): List<Name> =
        resolver.listRows(uri, listOf(idColumn, Contacts.DISPLAY_NAME), null, emptyList()) { Name(checkNotNull(it.findLong(idColumn)), it.getText(Contacts.DISPLAY_NAME)) }
            .distinctBy { it.id }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.text })
            .take(limit)

    private fun listValues(ids: List<Long>): List<Pair<Long, Pair<String, String>>> = resolver.listRows(
        Data.CONTENT_URI, listOf(Data.CONTACT_ID, Data.MIMETYPE, Data.DATA1),
        "${Data.CONTACT_ID} IN (${ids.joinToString(",") { "?" }}) AND ${Data.MIMETYPE} IN (?,?) AND ${Data.DATA1} IS NOT NULL",
        ids + listOf(Phone.CONTENT_ITEM_TYPE, Email.CONTENT_ITEM_TYPE),
    ) { checkNotNull(it.findLong(Data.CONTACT_ID)) to (it.getText(Data.MIMETYPE) to it.getText(Data.DATA1)) }

    private fun listAddresses(id: Long): List<ContactValue> = resolver.listRows(
        Data.CONTENT_URI, listOf(StructuredPostal.FORMATTED_ADDRESS, StructuredPostal.TYPE, StructuredPostal.LABEL),
        "${Data.CONTACT_ID}=? AND ${Data.MIMETYPE}=? AND ${StructuredPostal.FORMATTED_ADDRESS} IS NOT NULL", listOf(id, StructuredPostal.CONTENT_ITEM_TYPE),
    ) { row ->
        val type = row.findLong(StructuredPostal.TYPE)?.toInt() ?: StructuredPostal.TYPE_OTHER
        val label = StructuredPostal.getTypeLabel(app.resources, type, row.findText(StructuredPostal.LABEL)).toString().lowercase()
        ContactValue(label, row.getText(StructuredPostal.FORMATTED_ADDRESS).replace("\n", ", "))
    }.distinct()

    private fun findBirthday(id: Long): String? = resolver.listRows(
        Data.CONTENT_URI, listOf(Event.START_DATE), "${Data.CONTACT_ID}=? AND ${Data.MIMETYPE}=? AND ${Event.TYPE}=?",
        listOf(id, Event.CONTENT_ITEM_TYPE, Event.TYPE_BIRTHDAY),
    ) { it.findText(Event.START_DATE) }.firstNotNullOfOrNull { it }

    private companion object {
        const val IDS_PER_QUERY = 500
    }
}
