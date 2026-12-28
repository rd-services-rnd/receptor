package receptor.core.history

data class HistoryRow(val event: HistoryEvent, val latest: HistoryEvent? = null) {
    val visibleResult: HistoryEvent? get() = latest?.takeUnless {
        event is HistoryEvent.RequestArrived && it is HistoryEvent.ReplyEnded && it.outcome == HistoryEvent.Outcome.OK
    }

    val durationMs: Long? get() = when (val value = latest ?: event) {
        is HistoryEvent.SocketClosed -> value.lastedMs
        is HistoryEvent.ReplyStarted -> value.afterMs
        is HistoryEvent.ReplyEnded -> value.durationMs
        is HistoryEvent.RequestCancelled -> value.afterMs
        is HistoryEvent.ModuleCalled -> value.durationMs
        else -> null
    }?.takeIf { it >= MIN_DURATION_MS }

    private companion object {
        const val MIN_DURATION_MS = 100L
    }
}

fun buildHistoryRows(events: List<HistoryEvent>): List<HistoryRow> {
    val rows = mutableListOf<HistoryRow?>()
    val hosted = mutableMapOf<String, Int>()
    val direct = mutableListOf<Int>()
    var overlapping = false
    fun update(id: String?, event: HistoryEvent, finished: Boolean) {
        val index = when {
            id != null -> if (finished) hosted.remove(id) else hosted[id]
            direct.size == 1 && !overlapping -> if (finished) direct.removeAt(0) else direct.single()
            else -> null
        }
        if (index != null) {
            rows[index] = rows[index]?.copy(latest = event)
        } else if (finished) {
            if (id == null && direct.isNotEmpty()) {
                rows[direct.removeAt(0)] = null
                if (direct.isEmpty()) overlapping = false
            }
            rows.add(HistoryRow(event))
        }
    }
    for (event in events) {
        when (event) {
            is HistoryEvent.ProcessStarted -> {
                hosted.clear()
                direct.clear()
                overlapping = false
                rows.add(HistoryRow(event))
            }
            is HistoryEvent.RequestArrived -> {
                val id = event.requestId
                if (id == null && direct.isNotEmpty()) overlapping = true
                if (id == null) direct.add(rows.size) else hosted[id] = rows.size
                rows.add(HistoryRow(event))
            }
            is HistoryEvent.ReplyStarted -> update(event.requestId, event, false)
            is HistoryEvent.WorkChanged -> update(event.requestId, event, false)
            is HistoryEvent.ReplyEnded -> update(event.requestId, event, true)
            is HistoryEvent.RequestCancelled -> update(event.requestId, event, true)
            else -> rows.add(HistoryRow(event))
        }
    }
    return rows.filterNotNull().asReversed()
}
