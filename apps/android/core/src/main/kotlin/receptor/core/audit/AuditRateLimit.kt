package receptor.core.audit

import receptor.core.Clock

class AuditRateLimit(private val maxPerWindow: Int, private val windowMs: Long, private val clock: Clock) {
    private val admitted = ArrayDeque<Long>()

    @Synchronized
    fun admit(): Boolean {
        val now = clock.now()
        if (isFullAt(now)) return false
        admitted.addLast(now)
        return true
    }

    @Synchronized
    fun isFull(): Boolean = isFullAt(clock.now())

    private fun isFullAt(now: Long): Boolean {
        while (admitted.isNotEmpty() && now - admitted.first() >= windowMs) admitted.removeFirst()
        return admitted.size >= maxPerWindow
    }
}
