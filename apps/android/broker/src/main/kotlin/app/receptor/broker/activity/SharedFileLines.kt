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
            return getText(toPhoneLine(isOn, change.isFolder), listOf(change.itemName))
        }
        return getText(toAgentLine(isOn, change.isFolder), listOf(change.itemName, change.scope))
    }

    fun toApprovedLine(detail: String, getText: (Int, List<Any>) -> String): String {
        val change = SharedItem.parseAuditDetail(detail)
        return getText(if (change.isFolder) R.string.feed_folder_approved else R.string.feed_file_approved, listOf(change.itemName, change.scope))
    }

    private fun toPhoneLine(isOn: Boolean, isFolder: Boolean): Int = when {
        isFolder -> if (isOn) R.string.feed_folder_added else R.string.feed_folder_removed
        else -> if (isOn) R.string.feed_file_added else R.string.feed_file_removed
    }

    private fun toAgentLine(isOn: Boolean, isFolder: Boolean): Int = when {
        isFolder -> if (isOn) R.string.feed_folder_shared else R.string.feed_folder_unshared
        else -> if (isOn) R.string.feed_file_shared else R.string.feed_file_unshared
    }
}
