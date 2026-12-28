package app.receptor.broker.changes

import android.content.ContentProviderOperation
import android.content.ContentResolver
import android.content.ContentUris
import android.os.Build
import android.provider.ContactsContract
import android.provider.ContactsContract.AggregationExceptions
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Nickname
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.RawContacts
import app.receptor.broker.BrokerApp
import receptor.core.changes.ContactAccount
import receptor.core.changes.ContactCard
import receptor.core.changes.ContactDraft
import receptor.core.changes.ContactEdits
import receptor.core.changes.ContactEntry
import receptor.core.changes.ContactLabel
import receptor.core.changes.ContactNames
import receptor.core.changes.ContactStore
import receptor.core.changes.ContactValue
import receptor.core.cli.Reason
import receptor.core.cli.Reasons

internal class AndroidContactStore(private val app: BrokerApp) : ContactStore {
    private val resolver: ContentResolver get() = app.contentResolver

    private class RawContact(val id: Long, val account: ContactAccount, val canUpload: Boolean?)

    private class DataRow(val id: Long, val rawId: Long, val type: String, val columns: Map<String, String>) {
        fun get(column: String): String = columns.getValue(column)
    }

    override fun find(id: Long): ContactCard? {
        ItemStoreAccess.CONTACTS.requireChangeable(app)
        return readCard(id)
    }

    fun readCard(id: Long): ContactCard? {
        val contact = resolver.listRows(
            ContentUris.withAppendedId(Contacts.CONTENT_URI, id), listOf(Contacts.DISPLAY_NAME, Contacts.NAME_RAW_CONTACT_ID), null, emptyList(),
        ) { it.getText(Contacts.DISPLAY_NAME) to it.findLong(Contacts.NAME_RAW_CONTACT_ID) }.singleOrNull() ?: return null
        val (name, nameRawId) = contact
        val raws = listRawContacts(id)
        val rows = listDataRows(id)
        val editable = findEditable(raws, nameRawId)
        val readOnlyRawIds = raws.filter { it.canUpload == false }.map { it.id }.toSet()
        return ContactCard(
            id = id,
            name = name,
            names = readNames(rows.filter { it.rawId == (editable?.id ?: nameRawId) }),
            phones = listValues(rows, Phone.CONTENT_ITEM_TYPE, readOnlyRawIds, ::findPhoneLabel),
            emails = listValues(rows, Email.CONTENT_ITEM_TYPE, readOnlyRawIds, ::findEmailLabel),
            savedIn = raws.map { it.account.shownName }.distinct(),
            editableRawId = editable?.id,
        )
    }

    override fun findAccountForNew(): ContactAccount {
        ItemStoreAccess.CONTACTS.requireChangeable(app)
        val account = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            RawContacts.DefaultAccount.getDefaultAccountForNewContacts(resolver).account
        } else {
            ContactsContract.Settings.getDefaultAccount(resolver)
        }
        return account?.let { ContactAccount(it.name, it.type) } ?: ContactAccount.ON_PHONE
    }

    override fun add(draft: ContactDraft): Long = writeOrRefuse("Adding a contact failed") {
        val operations = ArrayList<ContentProviderOperation>()
        operations += ContentProviderOperation.newInsert(RawContacts.CONTENT_URI)
            .withValue(RawContacts.ACCOUNT_NAME, draft.savedIn.name)
            .withValue(RawContacts.ACCOUNT_TYPE, draft.savedIn.type)
            .build()
        fun insert(row: Map<String, Any?>) {
            operations += ContentProviderOperation.newInsert(Data.CONTENT_URI).withValueBackReference(Data.RAW_CONTACT_ID, 0)
                .apply { row.forEach { (column, value) -> withValue(column, value) } }.build()
        }
        listNameRows(draft.names).filter { it.hasText }.forEach { insert(it.toColumns()) }
        (draft.phones.map(::toPhoneRow) + draft.emails.map(::toEmailRow)).forEach(::insert)
        val rawUri = checkNotNull(resolver.applyBatch(ContactsContract.AUTHORITY, operations).first().uri)
        resolver.listRows(rawUri, listOf(RawContacts.CONTACT_ID), null, emptyList()) { it.findLong(RawContacts.CONTACT_ID) }.single() ?: error("no contact id")
    }

    override fun edit(card: ContactCard, edits: ContactEdits) = writeOrRefuse("Editing a contact failed") {
        val rawId = checkNotNull(card.editableRawId)
        val rows = listDataRows(card.id).filter { it.rawId == rawId }
        val joinedRawIds = listRawContacts(card.id).map { it.id } - rawId
        val operations = ArrayList(joinedRawIds.map { buildKeepTogether(rawId, it) })
        listNameRows(edits.names).zip(listNameRows(card.names)).filter { (new, old) -> new != old }.forEach { (new, _) ->
            operations += buildNameOperation(rawId, new, rows.firstOrNull { it.type == new.type }, isJoined = joinedRawIds.isNotEmpty())
        }
        edits.removed.flatMap { it.rowIds }.forEach { operations += ContentProviderOperation.newDelete(ContentUris.withAppendedId(Data.CONTENT_URI, it)).withExpectedCount(1).build() }
        (edits.addedPhones.map(::toPhoneRow) + edits.addedEmails.map(::toEmailRow)).forEach { operations += buildInsert(rawId, it) }
        resolver.applyBatch(ContactsContract.AUTHORITY, operations)
        Unit
    }

    override fun delete(card: ContactCard) = writeOrRefuse("Deleting a contact failed") {
        if (resolver.delete(ContentUris.withAppendedId(Contacts.CONTENT_URI, card.id), null, null) == 0) {
            throw Reasons.fail(Reason.FAILED, "Android didn't delete the contact.")
        }
    }

    private fun listRawContacts(contactId: Long): List<RawContact> {
        val canUploadByType = ContentResolver.getSyncAdapterTypes().filter { it.authority == ContactsContract.AUTHORITY }.associate { it.accountType to it.supportsUploading() }
        return resolver.listRows(
            RawContacts.CONTENT_URI, listOf(RawContacts._ID, RawContacts.ACCOUNT_NAME, RawContacts.ACCOUNT_TYPE),
            "${RawContacts.CONTACT_ID}=? AND ${RawContacts.DELETED}=0", listOf(contactId),
        ) { row ->
            val id = checkNotNull(row.findLong(RawContacts._ID))
            val type = row.findText(RawContacts.ACCOUNT_TYPE)
            if (type == null || type == RawContacts.getLocalAccountType(app)) RawContact(id, ContactAccount.ON_PHONE, canUpload = true)
            else RawContact(id, ContactAccount(row.findText(RawContacts.ACCOUNT_NAME), type), canUploadByType[type])
        }
    }

    private fun listDataRows(contactId: Long): List<DataRow> = resolver.listRows(
        Data.CONTENT_URI, listOf(Data._ID, Data.RAW_CONTACT_ID, Data.MIMETYPE) + TEXT_COLUMNS, "${Data.CONTACT_ID}=?", listOf(contactId),
    ) { row ->
        DataRow(
            checkNotNull(row.findLong(Data._ID)), checkNotNull(row.findLong(Data.RAW_CONTACT_ID)), row.getText(Data.MIMETYPE),
            TEXT_COLUMNS.associateWith(row::getText),
        )
    }.sortedBy { it.id }

    private fun findEditable(raws: List<RawContact>, nameRawId: Long?): RawContact? =
        raws.filter { it.canUpload != false }.sortedWith(compareByDescending<RawContact> { it.canUpload == true }.thenByDescending { it.id == nameRawId }).firstOrNull()

    private fun readNames(rows: List<DataRow>): ContactNames {
        fun read(type: String, column: String) = rows.firstOrNull { it.type == type }?.get(column).orEmpty()
        return ContactNames(
            given = read(StructuredName.CONTENT_ITEM_TYPE, StructuredName.GIVEN_NAME),
            family = read(StructuredName.CONTENT_ITEM_TYPE, StructuredName.FAMILY_NAME),
            nickname = read(Nickname.CONTENT_ITEM_TYPE, Nickname.NAME),
            organisation = read(Organization.CONTENT_ITEM_TYPE, Organization.COMPANY),
            job = read(Organization.CONTENT_ITEM_TYPE, Organization.TITLE),
        )
    }

    private fun listValues(rows: List<DataRow>, type: String, readOnlyRawIds: Set<Long>, findLabel: (Int, String) -> String): List<ContactValue> =
        rows.filter { it.type == type && it.get(Data.DATA1).isNotEmpty() }.groupBy { it.get(Data.DATA1) }.map { (value, same) ->
            val first = same.first()
            ContactValue(findLabel(first.get(Data.DATA2).toIntOrNull() ?: 0, first.get(Data.DATA3)), value, same.map { it.id }, same.none { it.rawId in readOnlyRawIds })
        }

    private fun findPhoneLabel(type: Int, label: String): String = Phone.getTypeLabel(app.resources, type, label).toString().lowercase()

    private fun findEmailLabel(type: Int, label: String): String = Email.getTypeLabel(app.resources, type, label).toString().lowercase()

    private data class NameRow(val type: String, val values: Map<String, String>) {
        val hasText: Boolean get() = values.values.any { it.isNotEmpty() }

        fun toColumns(): Map<String, Any?> = mapOf<String, Any?>(Data.MIMETYPE to type) + values.mapValues { (_, text) -> text.ifEmpty { null } }
    }

    private fun listNameRows(names: ContactNames) = listOf(
        NameRow(StructuredName.CONTENT_ITEM_TYPE, mapOf(StructuredName.GIVEN_NAME to names.given, StructuredName.FAMILY_NAME to names.family)),
        NameRow(Nickname.CONTENT_ITEM_TYPE, mapOf(Nickname.NAME to names.nickname)),
        NameRow(Organization.CONTENT_ITEM_TYPE, mapOf(Organization.COMPANY to names.organisation, Organization.TITLE to names.job)),
    )

    private fun buildNameOperation(rawId: Long, new: NameRow, current: DataRow?, isJoined: Boolean): ContentProviderOperation {
        val isName = new.type == StructuredName.CONTENT_ITEM_TYPE
        val shownFirst = if (isName && isJoined) mapOf(Data.IS_SUPER_PRIMARY to 1) else emptyMap()
        if (current == null) return buildInsert(rawId, new.toColumns() + shownFirst)
        val uri = ContentUris.withAppendedId(Data.CONTENT_URI, current.id)
        if (!new.hasText && !isName) return ContentProviderOperation.newDelete(uri).withExpectedCount(1).build()
        return ContentProviderOperation.newUpdate(uri).withExpectedCount(1).apply { new.values.forEach { (column, text) -> withValue(column, text.ifEmpty { null }) } }
            .apply { shownFirst.forEach { (column, value) -> withValue(column, value) } }.build()
    }

    private fun buildKeepTogether(rawId: Long, otherRawId: Long): ContentProviderOperation =
        ContentProviderOperation.newUpdate(AggregationExceptions.CONTENT_URI)
            .withValue(AggregationExceptions.TYPE, AggregationExceptions.TYPE_KEEP_TOGETHER)
            .withValue(AggregationExceptions.RAW_CONTACT_ID1, rawId)
            .withValue(AggregationExceptions.RAW_CONTACT_ID2, otherRawId)
            .build()

    private fun buildInsert(rawId: Long, row: Map<String, Any?>): ContentProviderOperation =
        ContentProviderOperation.newInsert(Data.CONTENT_URI).withValue(Data.RAW_CONTACT_ID, rawId)
            .apply { row.forEach { (column, value) -> withValue(column, value) } }.build()

    private fun toPhoneRow(entry: ContactEntry): Map<String, Any?> = mapOf(
        Data.MIMETYPE to Phone.CONTENT_ITEM_TYPE, Phone.NUMBER to entry.value,
        Phone.TYPE to when (entry.label) {
            ContactLabel.MOBILE -> Phone.TYPE_MOBILE
            ContactLabel.HOME -> Phone.TYPE_HOME
            ContactLabel.WORK -> Phone.TYPE_WORK
            ContactLabel.MAIN -> Phone.TYPE_MAIN
            ContactLabel.SCHOOL -> Phone.TYPE_CUSTOM
            ContactLabel.OTHER -> Phone.TYPE_OTHER
        },
        Phone.LABEL to findCustomLabel(entry.label),
    )

    private fun toEmailRow(entry: ContactEntry): Map<String, Any?> = mapOf(
        Data.MIMETYPE to Email.CONTENT_ITEM_TYPE, Email.ADDRESS to entry.value,
        Email.TYPE to when (entry.label) {
            ContactLabel.HOME -> Email.TYPE_HOME
            ContactLabel.WORK -> Email.TYPE_WORK
            ContactLabel.SCHOOL -> Email.TYPE_CUSTOM
            ContactLabel.MOBILE, ContactLabel.MAIN, ContactLabel.OTHER -> Email.TYPE_OTHER
        },
        Email.LABEL to findCustomLabel(entry.label),
    )

    private fun findCustomLabel(label: ContactLabel): String? = if (label == ContactLabel.SCHOOL) "School" else null

    private companion object {
        val TEXT_COLUMNS = listOf(Data.DATA1, Data.DATA2, Data.DATA3, Data.DATA4)
    }
}
