package receptor.core.changes

data class ContactValue(val label: String, val value: String, val rowIds: List<Long> = emptyList(), val canRemove: Boolean = true) {
    fun toText(): String = if (label.isEmpty()) ItemText.toShownLine(value) else "$label: ${ItemText.toShownLine(value)}"
}

data class ContactNames(val given: String = "", val family: String = "", val nickname: String = "", val organisation: String = "", val job: String = "") {
    fun hasName(): Boolean = listOf(given, family, nickname, organisation).any { it.isNotEmpty() }
}

data class ContactCard(
    val id: Long,
    val name: String,
    val names: ContactNames,
    val phones: List<ContactValue>,
    val emails: List<ContactValue>,
    val savedIn: List<String>,
    val editableRawId: Long?,
)

data class ContactDraft(val names: ContactNames, val phones: List<ContactEntry>, val emails: List<ContactEntry>, val savedIn: ContactAccount)

data class ContactAccount(val name: String?, val type: String?) {
    val shownName: String get() = name ?: THIS_PHONE

    companion object {
        const val THIS_PHONE = "This phone"
        val ON_PHONE = ContactAccount(null, null)
    }
}

data class ContactEdits(val names: ContactNames, val addedPhones: List<ContactEntry>, val addedEmails: List<ContactEntry>, val removed: List<ContactValue>)

interface ContactStore {
    fun find(id: Long): ContactCard?
    fun findAccountForNew(): ContactAccount
    fun add(draft: ContactDraft): Long
    fun edit(card: ContactCard, edits: ContactEdits)
    fun delete(card: ContactCard)
}
