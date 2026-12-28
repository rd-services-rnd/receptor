package app.receptor.broker.activity

import app.receptor.broker.R
import receptor.core.audit.AuditAction
import receptor.core.shared.SharedItem

internal object SharedFileLines {
    fun findPhotoSearchLine(action: AuditAction?, detail: String, getText: (Int, List<Any>) -> String): String? = when (action) {
        AuditAction.PHOTOS_SEARCH_ON -> getText(R.string.feed_turned_on, listOf(detail))
        AuditAction.PHOTOS_SEARCH_OFF -> getText(R.string.feed_turned_off, listOf(detail))
        AuditAction.PHOTOS_INDEX_CLEAR -> getText(R.string.feed_photo_index_cleared, emptyList())
        else -> null
    }

    fun toItemLine(isOn: Boolean, detail: String, getText: (Int, List<Any>) -> String): String {
        val change = SharedItem.parseAuditDetail(detail)
        if (change.scope == SharedItem.PHONE_SCOPE) {
            return getText(if (isOn) R.string.feed_file_added else R.string.feed_file_removed, listOf(change.itemName))
        }
        return getText(if (isOn) R.string.feed_file_shared else R.string.feed_file_unshared, listOf(change.itemName, change.scope))
    }
}
