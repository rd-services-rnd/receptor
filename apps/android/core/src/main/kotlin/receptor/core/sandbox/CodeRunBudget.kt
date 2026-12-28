package receptor.core.sandbox

import receptor.core.Clock

class CodeRunBudget(
    val timeoutMs: Long,
    private val clock: Clock,
) {
    init {
        require(timeoutMs in 1..SandboxLaunch.MAX_TIMEOUT_MS) { "a run's time limit is out of range" }
    }

    private var lastSampleAtMs = clock.now()
    private var spentMs = 0L

    @Synchronized
    fun advance(isHeld: Boolean): Long {
        val now = clock.now()
        val delta = (now - lastSampleAtMs).coerceAtLeast(0L)
        lastSampleAtMs = now
        if (!isHeld) spentMs = (spentMs + delta).coerceAtMost(timeoutMs)
        return budgetLeftMs()
    }

    @Synchronized
    fun budgetLeftMs(): Long = (timeoutMs - spentMs).coerceAtLeast(0L)

    @Synchronized
    fun isExpired(): Boolean = spentMs >= timeoutMs
}
