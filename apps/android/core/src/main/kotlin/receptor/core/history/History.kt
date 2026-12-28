package receptor.core.history

import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import receptor.core.Clock
import receptor.core.gateway.GatewayRequestId

class History(private val clock: Clock, private val elapsed: Clock = clock, private val enqueue: (HistoryEvent) -> Unit) {
    fun startTimer(): () -> Long {
        val start = elapsed.now()
        return { (elapsed.now() - start).coerceAtLeast(0) }
    }

    fun now(): Long = clock.now()

    fun record(event: (Long) -> HistoryEvent) = enqueue(event(clock.now()))

    companion object {
        val None = History(Clock { 0L }) {}
    }
}

class RequestTrace(
    private val history: History,
    rawId: String?,
    private val route: HistoryEvent.Route,
) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<RequestTrace> {
        private const val NOT_FOUND = 404
    }

    private val id = rawId?.takeIf(GatewayRequestId::isWellFormed)
    private val elapsedMs = history.startTimer()
    private val arrivedAt = history.now()
    private var isArrivalRecorded = false
    private var started = false
    private var ended = false
    private var failed = false
    private var timedOut = false

    @Synchronized
    fun timeout() { timedOut = true }

    init {
        if (route != HistoryEvent.Route.FILE) recordArrival()
    }

    private fun recordArrival() {
        if (isArrivalRecorded) return
        isArrivalRecorded = true
        history.record { HistoryEvent.RequestArrived(arrivedAt, id, route) }
    }

    @Synchronized
    fun reply(status: Int) {
        if (started || ended) return
        if (!isArrivalRecorded && status == NOT_FOUND) {
            ended = true
            return
        }
        started = true
        recordArrival()
        failed = status >= 400
        history.record { HistoryEvent.ReplyStarted(it, id, elapsedMs()) }
    }

    @Synchronized
    fun end(outcome: HistoryEvent.Outcome = HistoryEvent.Outcome.OK) {
        if (ended) return
        ended = true
        val result = when {
            outcome != HistoryEvent.Outcome.OK -> outcome
            timedOut -> HistoryEvent.Outcome.TIMED_OUT
            failed -> HistoryEvent.Outcome.FAILED
            else -> outcome
        }
        recordArrival()
        history.record { HistoryEvent.ReplyEnded(it, id, elapsedMs(), result) }
    }

    @Synchronized
    fun cancel() {
        if (ended) return
        ended = true
        if (isArrivalRecorded) history.record { HistoryEvent.RequestCancelled(it, id, elapsedMs()) }
    }

    @Synchronized
    fun work(state: HistoryEvent.Work) {
        if (ended) return
        recordArrival()
        history.record { HistoryEvent.WorkChanged(it, id, state) }
    }
}
