package receptor.core.history

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import receptor.core.Clock
import receptor.core.FailureRecorder
import receptor.core.catchAndRecordFailure

private const val PRUNE_BATCH_SIZE = 200

class HistoryStore(
    scope: CoroutineScope,
    private val clock: Clock,
    private val recordFailure: FailureRecorder,
    private val read: () -> List<String>,
    private val append: (List<String>) -> Unit,
    private val replace: (List<String>) -> Unit,
    elapsed: Clock = clock,
) {
    private sealed interface Change {
        class Add(val event: HistoryEvent) : Change
        data object Prune : Change
        class Clear(val result: CompletableDeferred<Boolean>) : Change
    }

    private val changes = Channel<Change>(HistoryEvent.MAX_EVENTS)
    private val current = MutableStateFlow(emptyList<HistoryEvent>())
    val events = current.asStateFlow()
    val history = History(clock, elapsed) {
        if (!changes.trySend(Change.Add(it)).isSuccess) recordFailure("Connection history queue full")
    }

    init {
        scope.launch {
            val rows = recordFailure.catchAndRecordFailure("Connection history read failed", block = read).getOrDefault(emptyList())
            val stored = ArrayDeque(rows.mapNotNull { HistoryEvent.parse(it, recordFailure) })
            var dirty = stored.size != rows.size
            var first: Change = Change.Prune
            while (true) {
                val clearing = mutableListOf<CompletableDeferred<Boolean>>()
                val added = mutableListOf<HistoryEvent>()
                var change = first
                for (index in 1..HistoryEvent.MAX_EVENTS) {
                    when (change) {
                        is Change.Add -> {
                            stored.addLast(change.event)
                            added += change.event
                        }
                        is Change.Clear -> {
                            clearing += change.result
                            stored.clear()
                            dirty = true
                        }
                        Change.Prune -> Unit
                    }
                    if (index == HistoryEvent.MAX_EVENTS) break
                    change = changes.tryReceive().getOrNull() ?: break
                }
                val now = clock.now()
                if (stored.removeAll { it.atMs <= now - HistoryEvent.RETENTION_MS }) dirty = true
                while (stored.size > HistoryEvent.MAX_EVENTS) {
                    repeat(PRUNE_BATCH_SIZE) { stored.removeFirst() }
                    dirty = true
                }
                if (dirty || added.isNotEmpty()) {
                    dirty = recordFailure.catchAndRecordFailure("Connection history write failed") {
                        if (dirty) replace(stored.map { it.toRow() }) else append(added.map { it.toRow() })
                    }.isFailure
                }
                current.value = stored.toList()
                clearing.forEach { it.complete(!dirty) }
                first = changes.receive()
            }
        }
    }

    fun prune() { changes.trySend(Change.Prune) }
    suspend fun clear(): Boolean {
        val result = CompletableDeferred<Boolean>()
        changes.send(Change.Clear(result))
        return result.await()
    }
}
