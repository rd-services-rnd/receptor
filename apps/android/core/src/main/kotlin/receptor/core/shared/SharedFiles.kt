package receptor.core.shared

import kotlinx.serialization.Serializable
import receptor.core.ReceptorJson
import receptor.core.approval.listOpen
import receptor.core.approval.withRequest

sealed interface FileRequestDecision {
    data object Ask : FileRequestDecision
    data class Waiting(val request: FileRequest) : FileRequestDecision
    data class Shared(val item: SharedItem) : FileRequestDecision
    data object Busy : FileRequestDecision
    data object Declined : FileRequestDecision
}

@Serializable
data class SharedFiles(
    val photos: List<SharedPhoto> = emptyList(),
    val items: List<SharedItem> = emptyList(),
    val requests: List<FileRequest> = emptyList(),
) {
    val freePicks get() = (MAX_PICKS - photos.size - items.size).coerceAtLeast(0)
    val uris: Set<String> get() = (photos.map { it.uri } + items.map { it.uri }).toSet()

    fun findItem(id: String): SharedItem? = items.firstOrNull { it.id == id }

    fun findPhoto(id: String): SharedPhoto? = photos.firstOrNull { it.id == id }

    fun listItemsFor(connectionId: String): List<SharedItem> = items.filter { it.isSharedWith(connectionId) }

    fun listUncollectedItemsFor(connectionId: String): List<SharedItem> = items.filter { connectionId in it.uncollectedIds }

    fun listOpenRequests(nowMs: Long): List<FileRequest> = requests.listOpen(nowMs)

    fun decideRequest(words: RequestWords, connectionId: String, nowMs: Long): FileRequestDecision {
        val own = requests.filter { it.connectionId == connectionId }
        own.firstOrNull { it.isOpen(nowMs) }?.let {
            return if (it.words.isSameAs(words)) FileRequestDecision.Waiting(it) else FileRequestDecision.Busy
        }
        if (own.any { it.isQuieting(nowMs) }) return FileRequestDecision.Declined
        return own.asReversed().filter { it.words.isSameAs(words) }
            .mapNotNull { (it.answer as? FileRequestAnswer.Shared)?.itemId?.let(::findItem) }
            .firstOrNull { it.isSharedWith(connectionId) }
            ?.let(FileRequestDecision::Shared) ?: FileRequestDecision.Ask
    }

    fun withRequest(request: FileRequest, nowMs: Long): SharedFiles =
        copy(requests = requests.withRequest(request, nowMs))

    fun withDecline(requestId: String, atMs: Long): SharedFiles = withAnswer(requestId, FileRequestAnswer.Declined, atMs)

    fun withPhotos(added: List<SharedPhoto>): SharedFiles {
        val known = photos.map { it.uri }.toSet()
        return copy(photos = photos + added.distinctBy { it.uri }.filter { it.uri !in known }.take(freePicks))
    }

    fun withItem(picked: PickedItem, id: String, connectionIds: List<String>): SharedFiles {
        items.firstOrNull { it.uri == picked.uri }?.let { known -> return replaceItem(known.copy(connectionIds = (known.connectionIds + connectionIds).distinct())) }
        if (freePicks == 0) return this
        return copy(items = items + SharedItem(id, ShownName.build(picked.name, items.map { it.name }), picked.isFolder, picked.uri, connectionIds))
    }

    fun withItemForRequest(picked: PickedItem, id: String, request: FileRequest, atMs: Long): SharedFiles {
        val shared = withItem(picked, id, listOf(request.connectionId))
        val item = shared.items.firstOrNull { it.uri == picked.uri } ?: return this
        return shared.withAnswer(request.id, FileRequestAnswer.Shared(item.id), atMs)
    }

    fun withAccess(itemId: String, connectionId: String, isShared: Boolean): SharedFiles {
        val item = findItem(itemId) ?: return this
        return replaceItem(if (isShared) item.withAgent(connectionId) else item.withoutAgent(connectionId))
    }

    fun withApprovedAccess(itemId: String, connectionId: String): SharedFiles {
        val item = findItem(itemId)?.takeUnless { it.isSharedWith(connectionId) } ?: return this
        return replaceItem(item.withAgent(connectionId).copy(uncollectedIds = item.uncollectedIds + connectionId))
    }

    fun withCollectedAccess(connectionId: String): SharedFiles =
        copy(items = items.map { it.copy(uncollectedIds = it.uncollectedIds - connectionId) })

    fun withoutItem(id: String): SharedFiles = copy(items = items.filterNot { it.id == id })

    fun withoutPhotos(ids: Set<String>): SharedFiles = copy(photos = photos.filterNot { it.id in ids })

    fun withoutConnection(id: String): SharedFiles =
        copy(items = items.map { it.withoutAgent(id) }, requests = requests.filterNot { it.connectionId == id })

    private fun replaceItem(item: SharedItem) = copy(items = items.map { if (it.id == item.id) item else it })

    private fun withAnswer(requestId: String, answer: FileRequestAnswer, atMs: Long) =
        copy(requests = requests.map { if (it.id == requestId) it.copy(answer = answer, answeredAtMs = atMs) else it })

    fun toStored(): String = ReceptorJson.encodeToString(serializer(), this)

    companion object {
        const val MAX_PICKS = 500
        val EMPTY = SharedFiles()

        fun parse(stored: String?, recordInputFailure: (String) -> Unit): SharedFiles {
            if (stored == null) return EMPTY
            return runCatching { ReceptorJson.decodeFromString(serializer(), stored) }.getOrElse {
                recordInputFailure("Invalid stored shared files")
                EMPTY
            }
        }
    }
}
