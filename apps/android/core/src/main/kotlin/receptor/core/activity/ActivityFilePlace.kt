package receptor.core.activity

import receptor.core.changes.ItemText
import receptor.core.files.AppFolders
import receptor.core.files.AppStorage

sealed interface ActivityFolder {
    data object Agent : ActivityFolder
    data class Named(val name: String) : ActivityFolder
    data object Unnamed : ActivityFolder
}

data class ActivityFilePlace(val name: String, val folder: ActivityFolder) {
    companion object {
        fun build(path: String, folders: AppFolders): ActivityFilePlace = ActivityFilePlace(
            name = findName(path),
            folder = if (folders.find(path) == AppStorage.Elsewhere) buildNamed(path) else ActivityFolder.Agent,
        )

        fun buildShared(path: String): ActivityFilePlace = ActivityFilePlace(
            name = findName(path),
            folder = if (path.count { it == '/' } > 1) buildNamed(path) else ActivityFolder.Unnamed,
        )

        fun findKind(name: String): String? =
            name.substringAfterLast('.', "").takeIf { it.length in 1..MAX_KIND_LENGTH && it.all(Char::isLetterOrDigit) }?.uppercase()

        private fun findName(path: String): String = ItemText.toShownLine(path.trimEnd('/').substringAfterLast('/'))

        private fun buildNamed(path: String): ActivityFolder {
            val name = path.trimEnd('/').substringBeforeLast('/', "").substringAfterLast('/')
            return if (name.isEmpty() || name.all(Char::isDigit)) ActivityFolder.Unnamed else ActivityFolder.Named(ItemText.toShownLine(name))
        }

        private const val MAX_KIND_LENGTH = 5
    }
}
