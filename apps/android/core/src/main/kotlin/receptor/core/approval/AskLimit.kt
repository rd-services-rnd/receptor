package receptor.core.approval

class AskLimit {
    sealed interface Start {
        data object Opened : Start

        data class Paused(val minutesLeft: Long) : Start

        data object TooManyOpen : Start
    }

    private val misses = ArrayDeque<Long>()
    private var openRequests = 0
    private var pausedUntil = 0L

    @Synchronized
    fun start(now: Long): Start {
        if (pausedUntil > now) return Start.Paused((pausedUntil - now + ROUND_UP_TO_A_MINUTE_MS) / MINUTE_MS)
        if (openRequests >= MAX_OPEN_REQUESTS) return Start.TooManyOpen
        openRequests++
        return Start.Opened
    }

    @Synchronized
    fun end(now: Long, isMiss: Boolean) {
        openRequests--
        if (!isMiss) return
        misses.addLast(now)
        while (now - misses.first() > WINDOW_MS) misses.removeFirst()
        if (misses.size >= MISSES_BEFORE_PAUSE) {
            pausedUntil = now + WINDOW_MS
            misses.clear()
        }
    }

    companion object {
        const val WINDOW_MS = 10 * 60_000L
        const val MISSES_BEFORE_PAUSE = 3
        const val MAX_OPEN_REQUESTS = 3
        private const val MINUTE_MS = 60_000L
        private const val ROUND_UP_TO_A_MINUTE_MS = MINUTE_MS - 1
    }
}
