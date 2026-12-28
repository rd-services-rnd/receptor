package receptor.core.notifications

data class WideAccess(val sinceMs: Long?, val checkInAtMs: Long) {
    fun isCheckInDue(nowMs: Long): Boolean = nowMs >= checkInAtMs

    fun toCheckedIn(nowMs: Long): WideAccess = copy(checkInAtMs = nowMs + CHECK_IN_INTERVAL_MS)

    companion object {
        private const val DAY_MS = 86_400_000L
        const val FIRST_CHECK_IN_AFTER_MS = 14 * DAY_MS
        const val CHECK_IN_INTERVAL_MS = 30 * DAY_MS

        fun buildStarted(nowMs: Long): WideAccess = WideAccess(sinceMs = nowMs, checkInAtMs = nowMs + FIRST_CHECK_IN_AFTER_MS)

        fun buildWithUnknownStart(nowMs: Long): WideAccess = buildStarted(nowMs).copy(sinceMs = null)
    }
}
