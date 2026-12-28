package app.receptor.broker

import android.content.ContentValues
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import android.provider.ContactsContract.Data
import app.receptor.broker.changes.AndroidContactReader
import app.receptor.broker.changes.AndroidContactStore
import receptor.core.changes.ContactAccount
import receptor.core.changes.ContactDraft
import receptor.core.changes.ContactEdits
import receptor.core.changes.ContactEntry
import receptor.core.changes.ContactLabel
import receptor.core.changes.ContactNames
import receptor.core.cli.CommandFailure
import receptor.core.items.ContactSearch
import receptor.core.items.ContactSummary

internal object ContactChangeChecks {
    private val draft = ContactDraft(
        ContactNames("Ana", "Diaz", "Annie", "Acme", "Baker"),
        listOf(ContactEntry(ContactLabel.MOBILE, "0491 570 156"), ContactEntry(ContactLabel.SCHOOL, "03 7010 0000")),
        listOf(ContactEntry(ContactLabel.WORK, "ana@example.com")), ContactAccount.ON_PHONE,
    )

    fun verifyRefusedWithoutAccess(app: BrokerApp) {
        val refusal = runCatching { AndroidContactStore(app).find(1) }.exceptionOrNull() as? CommandFailure
        check(refusal?.reason == "ability-off") { "Got $refusal" }
    }

    fun verify(app: BrokerApp) {
        val store = AndroidContactStore(app)
        verifyOneContact(store)
        verifyJoinedContact(store)
        verifyReading(app, store)
    }

    private fun verifyReading(app: BrokerApp, store: AndroidContactStore) {
        val reader = AndroidContactReader(app, store)
        val id = store.add(draft)
        val otherId = store.add(ContactDraft(ContactNames("Bo", "Chen"), emptyList(), emptyList(), ContactAccount.ON_PHONE))
        val card = checkNotNull(store.find(id))
        addRow(app, card.editableRawId, mapOf(Data.MIMETYPE to StructuredPostal.CONTENT_ITEM_TYPE, StructuredPostal.STREET to "1 Example St", StructuredPostal.CITY to "Sydney", StructuredPostal.TYPE to StructuredPostal.TYPE_HOME))
        addRow(app, card.editableRawId, mapOf(Data.MIMETYPE to Event.CONTENT_ITEM_TYPE, Event.START_DATE to "1990-02-03", Event.TYPE to Event.TYPE_BIRTHDAY))

        val ana = ContactSummary(id, "Ana Diaz", listOf("0491 570 156", "03 7010 0000"), listOf("ana@example.com"))
        val bo = ContactSummary(otherId, "Bo Chen", emptyList(), emptyList())
        val searches = mapOf(
            ContactSearch.Everyone to listOf(ana, bo), ContactSearch.ByName("dia") to listOf(ana), ContactSearch.ByName("nobody") to emptyList(),
            ContactSearch.ByPhone("0491570156") to listOf(ana), ContactSearch.ByEmail("ana@example.com") to listOf(ana),
        )
        for ((search, expected) in searches) {
            val found = reader.search(search, 10)
            check(found == expected) { "$search found $found" }
        }
        check(reader.search(ContactSearch.Everyone, 1) == listOf(ana)) { "The limit was not kept" }
        val details = checkNotNull(reader.findDetails(id))
        check(details.birthday == "1990-02-03" && details.addresses.single().toText().startsWith("home: 1 Example St")) { "Details $details" }
        listOf(id, otherId).forEach { store.delete(checkNotNull(store.find(it))) }
    }

    private fun addRow(app: BrokerApp, rawId: Long?, row: Map<String, Any>) {
        val values = ContentValues().apply { put(Data.RAW_CONTACT_ID, rawId); row.forEach { (column, value) -> put(column, value.toString()) } }
        checkNotNull(app.contentResolver.insert(Data.CONTENT_URI, values))
    }

    private fun verifyOneContact(store: AndroidContactStore) {
        check(store.findAccountForNew() == ContactAccount.ON_PHONE) { "New contacts go to ${store.findAccountForNew()}" }
        val names = draft.names
        val id = store.add(draft)
        val added = checkNotNull(store.find(id))
        check(added.names == names && added.name == "Ana Diaz" && added.savedIn == listOf(ContactAccount.THIS_PHONE)) { "Added $added" }
        check(added.phones.map { it.toText() } == listOf("mobile: 0491 570 156", "school: 03 7010 0000")) { "Added ${added.phones}" }
        check(added.emails.map { it.toText() } == listOf("work: ana@example.com")) { "Added ${added.emails}" }

        val changed = ContactNames("Ana", "Lee", organisation = "Acme")
        store.edit(added, ContactEdits(changed, listOf(ContactEntry(ContactLabel.HOME, "03 7010 0001")), emptyList(), listOf(added.phones.first()) + added.emails))
        val edited = checkNotNull(store.find(id))
        check(edited.names == changed && edited.name == "Ana Lee") { "Edited $edited" }
        check(edited.phones.map { it.toText() } == listOf("school: 03 7010 0000", "home: 03 7010 0001") && edited.emails.isEmpty()) { "Edited $edited" }

        store.delete(edited)
        check(store.find(id) == null) { "The contact is still there" }
    }

    private fun verifyJoinedContact(store: AndroidContactStore) {
        val firstId = store.add(draft)
        val secondId = store.add(draft)
        val joined = checkNotNull(store.find(secondId) ?: store.find(firstId))
        check(joined.phones.first().rowIds.size == 2) { "Android kept the two cards apart: $joined" }

        store.edit(joined, ContactEdits(joined.names.copy(family = "Lee"), emptyList(), emptyList(), listOf(joined.phones.first())))
        val edited = checkNotNull(store.find(joined.id))
        check(edited.name == "Ana Lee" && edited.names.family == "Lee") { "Renamed $edited" }
        check(edited.phones.map { it.value to it.rowIds.size } == listOf("03 7010 0000" to 2)) { "The cards came apart: $edited" }

        store.delete(edited)
        check(store.find(joined.id) == null) { "The joined contact is still there" }
    }
}
