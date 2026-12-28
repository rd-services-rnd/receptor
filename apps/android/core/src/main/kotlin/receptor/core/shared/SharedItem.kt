package receptor.core.shared

import kotlinx.serialization.Serializable

data class PickedItem(val name: String, val isFolder: Boolean, val uri: String)

@Serializable
data class SharedItem(val id: String, val name: String, val isFolder: Boolean, val uri: String, val connectionIds: List<String>) {
    val agentPath get() = "$ROOT/$name"

    fun isSharedWith(connectionId: String): Boolean = connectionId in connectionIds

    fun buildAuditDetail(scope: String): String = scope + AUDIT_SEPARATOR + name.replace(AUDIT_SEPARATOR, " ")

    companion object {
        const val ROOT = "shared"
        const val PHONE_SCOPE = "This phone"
        private const val AUDIT_SEPARATOR = ": "

        fun parseAuditDetail(detail: String): SharedItemChange =
            SharedItemChange(scope = detail.substringBeforeLast(AUDIT_SEPARATOR, ""), itemName = detail.substringAfterLast(AUDIT_SEPARATOR))
    }
}

data class SharedItemChange(val scope: String, val itemName: String)

@Serializable
data class SharedPhoto(val id: String, val uri: String, val width: Int, val height: Int, val takenAtMs: Long? = null)
