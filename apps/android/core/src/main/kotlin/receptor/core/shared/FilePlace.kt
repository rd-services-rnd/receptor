package receptor.core.shared

import java.io.InputStream

data class FileFacts(val name: String, val isFolder: Boolean, val sizeBytes: Long?, val modifiedMs: Long?)

interface FilePlace {
    suspend fun find(parts: List<String>): FileFacts?
    suspend fun list(parts: List<String>): List<FileFacts>
    suspend fun <T> read(parts: List<String>, use: suspend (InputStream) -> T): T
}

class ReachedFile(private val place: FilePlace, private val parts: List<String>, val path: String, val facts: FileFacts) {
    suspend fun list(): List<FileFacts> = place.list(parts)

    suspend fun <T> read(use: suspend (InputStream) -> T): T = place.read(parts, use)

    fun buildChildPath(child: FileFacts): String = if (path.isEmpty()) AgentPath.Own(listOf(child.name)).buildText() else "$path/${child.name}"
}

class ReachableFiles(
    private val getShared: () -> SharedFiles,
    private val openItem: (SharedItem) -> FilePlace,
    private val findOwn: (connectionId: String) -> FilePlace?,
) {
    fun listShared(connectionId: String): List<SharedItem> = getShared().listItemsFor(connectionId)

    fun hasOwn(connectionId: String): Boolean = findOwn(connectionId) != null

    suspend fun get(path: AgentPath, connectionId: String): ReachedFile = when (path) {
        is AgentPath.Shared -> getShared(path.parts, connectionId)
        is AgentPath.Own -> getOwn(path, connectionId)
    }

    private suspend fun getShared(parts: List<String>, connectionId: String): ReachedFile {
        val path = (listOf(SharedItem.ROOT) + parts).joinToString("/")
        if (parts.isEmpty()) throw FileReachText.buildFolder(path)
        val item = listShared(connectionId).firstOrNull { it.name == parts.first() } ?: throw FileReachText.buildOutOfReach(path)
        return reach(openItem(item), parts.drop(1), path)
    }

    private suspend fun getOwn(own: AgentPath.Own, connectionId: String): ReachedFile {
        val path = own.buildText()
        return reach(findOwn(connectionId) ?: throw FileReachText.buildOwnInShell(path), own.parts, path)
    }

    private suspend fun reach(place: FilePlace, parts: List<String>, path: String): ReachedFile =
        ReachedFile(place, parts, path, place.find(parts) ?: throw FileReachText.buildMissing(path))
}
