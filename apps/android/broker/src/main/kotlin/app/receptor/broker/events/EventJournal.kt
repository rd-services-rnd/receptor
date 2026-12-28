package app.receptor.broker.events

import receptor.core.events.EventFilter

interface EventJournal {
    fun lastSeq(): Long

    fun list(connectionId: String, afterSeq: Long, sinceMs: Long, type: String?, filter: EventFilter, limit: Int): List<Events.Event>

    suspend fun wait(connectionId: String, afterSeq: Long, type: String?, filter: EventFilter, timeoutMs: Long, limit: Int): List<Events.Event>
}
