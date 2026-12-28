package app.receptor.broker.remote

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import receptor.core.Clock
import receptor.core.gateway.GatewayLinkCode
import receptor.core.gateway.GatewayLinkCodePending

sealed interface LinkCodeState {
    data object None : LinkCodeState
    data object Asking : LinkCodeState
    data class Answered(val code: GatewayLinkCode, val atMs: Long) : LinkCodeState
}

internal class LinkCodeTracker(
    private val clock: Clock,
    private val scope: CoroutineScope,
    private val onChanged: () -> Unit,
) {
    private val lock = Any()
    private var pending: GatewayLinkCodePending? = null
    private var timer: Job? = null
    private var nextRequestId = 0L

    @Volatile var state: LinkCodeState = LinkCodeState.None
        private set

    fun current(): LinkCodeState {
        val timedOutId = synchronized(lock) {
            pending?.takeIf { it.isTimedOut(clock.now()) }?.requestId
        }
        if (timedOutId != null) expire(timedOutId)
        return state
    }

    fun request(runtimeInstance: String?, startService: () -> Boolean) {
        val request = synchronized(lock) {
            timer?.cancel()
            timer = null
            GatewayLinkCodePending(++nextRequestId, clock.now(), runtimeInstance).also {
                pending = it
                state = LinkCodeState.Asking
            }
        }
        if (!startService()) {
            synchronized(lock) { if (pending?.requestId == request.requestId) setLocked(failedState()) }
        } else {
            val job = scope.launch {
                delay(GatewayLinkCodePending.TIMEOUT_MS)
                expire(request.requestId)
            }
            synchronized(lock) {
                if (pending?.requestId == request.requestId) timer = job else job.cancel()
            }
        }
        onChanged()
    }

    fun answer(code: GatewayLinkCode) {
        synchronized(lock) { setLocked(LinkCodeState.Answered(code, clock.now())) }
        onChanged()
    }

    fun reset() {
        synchronized(lock) { setLocked(LinkCodeState.None) }
    }

    fun onHeartbeat(reportedInstance: String?, startError: String?) {
        val failed = synchronized(lock) {
            val p = pending ?: return
            if (!p.shouldFailOnHeartbeat(reportedInstance, startError, clock.now())) return
            setLocked(failedState())
            true
        }
        if (failed) onChanged()
    }

    fun onStop() {
        synchronized(lock) {
            if (pending == null) return
            setLocked(failedState())
        }
    }

    private fun expire(requestId: Long) {
        val expired = synchronized(lock) {
            if (pending?.requestId != requestId) return
            setLocked(failedState())
            true
        }
        if (expired) onChanged()
    }

    private fun failedState() = LinkCodeState.Answered(GatewayLinkCode.Failed, clock.now())

    private fun setLocked(next: LinkCodeState) {
        timer?.cancel()
        timer = null
        pending = null
        state = next
    }
}
