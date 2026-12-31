package receptor.core.approval

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi

data class ApprovalAskResult<Reply>(
    val reply: Reply,
    val isAnsweredByOwner: Boolean,
    val isTimedOut: Boolean,
)

class ApprovalPool<Req : Any, Reply : Any, Ended : Any>(
    private val maxEnded: Int = DEFAULT_MAX_ENDED,
) {
    private class Entry<Req, Reply>(
        val request: Req,
        val createdAt: Long,
        val deferred: CompletableDeferred<Reply>,
    )

    private val lock = Any()
    private val open = LinkedHashMap<String, Entry<Req, Reply>>()
    private val ownerAnswered = HashSet<String>()
    private val closedByOwner = HashSet<String>()
    private val ended = object : LinkedHashMap<String, Ended>(maxEnded + 16, 0.75f, false) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Ended>?): Boolean = size > maxEnded
    }

    fun addOpen(id: String, request: Req, createdAt: Long, deferred: CompletableDeferred<Reply>) {
        synchronized(lock) {
            open[id] = Entry(request, createdAt, deferred)
        }
    }

    fun pending(): List<Req> = synchronized(lock) {
        open.values.sortedBy { it.createdAt }.map { it.request }
    }

    fun find(id: String): Req? = synchronized(lock) { open[id]?.request }

    fun closeUnanswered(id: String) {
        synchronized(lock) { if (id in open) closedByOwner.add(id) }
    }

    fun isClosedByOwner(id: String): Boolean = synchronized(lock) { id in closedByOwner }

    fun findLastEnded(matches: (Ended) -> Boolean): Ended? = synchronized(lock) { ended.values.lastOrNull(matches) }

    fun ended(id: String): Ended? = synchronized(lock) { ended[id] }

    fun anyOpen(): Boolean = synchronized(lock) { open.isNotEmpty() }

    fun answer(id: String, reply: Reply): Boolean = synchronized(lock) {
        val entry = open.remove(id) ?: return false
        complete(id, entry, reply, isByOwner = true)
    }

    private fun complete(id: String, entry: Entry<Req, Reply>, reply: Reply, isByOwner: Boolean): Boolean {
        if (isByOwner) ownerAnswered.add(id)
        if (entry.deferred.complete(reply)) return true
        if (isByOwner) ownerAnswered.remove(id)
        return false
    }

    fun endWhere(predicate: (Req) -> Boolean, reply: Reply, isByOwner: Boolean) {
        synchronized(lock) {
            val iterator = open.entries.iterator()
            while (iterator.hasNext()) {
                val (id, entry) = iterator.next()
                if (predicate(entry.request)) {
                    iterator.remove()
                    complete(id, entry, reply, isByOwner)
                }
            }
        }
    }

    fun finishAsk(
        id: String,
        request: Req,
        deferred: CompletableDeferred<Reply>,
        timedReply: Reply?,
        timeoutFallback: Reply,
        buildEnded: (ApprovalAskResult<Reply>) -> Ended,
    ): ApprovalAskResult<Reply> = synchronized(lock) {
        val current = open[id]
        val removed = if (current != null && current.request === request) open.remove(id) else null
        val byOwner = ownerAnswered.remove(id)
        val completedReply: Reply? = when {
            timedReply != null -> timedReply
            removed == null && deferred.isCompleted && !deferred.isCancelled -> {
                @OptIn(ExperimentalCoroutinesApi::class)
                deferred.getCompleted()
            }
            else -> null
        }
        val result = if (completedReply != null) {
            ApprovalAskResult(completedReply, isAnsweredByOwner = byOwner, isTimedOut = false)
        } else {
            ApprovalAskResult(timeoutFallback, isAnsweredByOwner = false, isTimedOut = true)
        }
        closedByOwner.remove(id)
        ended[id] = buildEnded(result)
        result
    }

    internal fun ownerAnsweredCount(): Int = synchronized(lock) { ownerAnswered.size }

    private companion object {
        const val DEFAULT_MAX_ENDED = 50
    }
}
