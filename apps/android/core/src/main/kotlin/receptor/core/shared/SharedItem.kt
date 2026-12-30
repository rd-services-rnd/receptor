package receptor.core.shared

import kotlinx.serialization.Serializable

data class PickedItem(val name: String, val isFolder: Boolean, val uri: String)

@Serializable
data class SharedItem(
    val id: String,
    val name: String,
    val isFolder: Boolean,
    val uri: String,
    val connectionIds: List<String>,
    val uncollectedIds: List<String> = emptyList(),
) {
    val agentPath get() = "$ROOT/$name"

    fun isSharedWith(connectionId: String): Boolean = connectionId in connectionIds

    fun withAgent(connectionId: String): SharedItem = withoutAgent(connectionId).let { it.copy(connectionIds = it.connectionIds + connectionId) }

    fun withoutAgent(connectionId: String): SharedItem =
        copy(connectionIds = connectionIds - connectionId, uncollectedIds = uncollectedIds - connectionId)

    fun buildAuditDetail(scope: String): String = scope + AUDIT_SEPARATOR + name.replace(AUDIT_SEPARATOR, " ") + if (isFolder) FOLDER_MARK else ""

    companion object {
        const val ROOT = "shared"
        const val PHONE_SCOPE = "This phone"
        private const val AUDIT_SEPARATOR = ": "
        private const val FOLDER_MARK = "/"

        fun parseAuditDetail(detail: String): SharedItemChange = SharedItemChange(
            scope = detail.substringBeforeLast(AUDIT_SEPARATOR, ""),
            itemName = detail.substringAfterLast(AUDIT_SEPARATOR).removeSuffix(FOLDER_MARK),
            isFolder = detail.endsWith(FOLDER_MARK),
        )
    }
}

data class SharedItemChange(val scope: String, val itemName: String, val isFolder: Boolean)

@Serializable
data class SharedPhoto(val id: String, val uri: String, val width: Int, val height: Int, val takenAtMs: Long? = null)
