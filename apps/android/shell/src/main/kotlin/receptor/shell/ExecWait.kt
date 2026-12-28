package receptor.shell

import receptor.core.Clock
import receptor.core.FailureRecorder
import receptor.core.catchAndRecordFailureRethrowingCancellation

object ExecWait {
    suspend fun await(
        timeoutMs: Long,
        held: suspend () -> Boolean,
        onTick: suspend (elapsedMs: Long) -> Unit = {},
        recordFailure: FailureRecorder,
        clock: Clock = Clock(System::currentTimeMillis),
        holdPollMs: Long = Shell.HOLD_POLL_MS,
        tickMs: Long = Shell.TICK_MS,
        waitSlice: suspend (sliceMs: Long) -> Boolean,
    ): Boolean {
        val started = clock.now()
        var counted = 0L
        var sinceTick = 0L
        while (counted < timeoutMs) {
            val slice = minOf(holdPollMs, timeoutMs - counted)
            val t0 = clock.now()
            if (waitSlice(slice)) return true
            val spent = (clock.now() - t0).coerceAtLeast(0L)
            if (!recordFailure.catchAndRecordFailureRethrowingCancellation("Shell hold check failed") { held() }.getOrDefault(false)) {
                counted += spent
            }
            sinceTick += spent
            if (sinceTick >= tickMs) {
                sinceTick = 0L
                onTick((clock.now() - started).coerceAtLeast(0L))
            }
        }
        return false
    }
}
