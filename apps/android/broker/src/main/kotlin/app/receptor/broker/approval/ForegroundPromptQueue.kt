package app.receptor.broker.approval

import receptor.core.Clock

class ForegroundPromptQueue(
    private val clock: Clock,
    private val expiryMs: Long = EXPIRY_MS,
) {
    private var foregroundCount = 0
    private var pending: Pending? = null

    private class Pending(val key: Any?, val atMs: Long, val open: () -> Unit)

    val isForeground: Boolean
        @Synchronized get() = foregroundCount > 0

    fun onResumed() {
        takeIfFreshOnResume()?.invoke()
    }

    @Synchronized
    fun onPaused() {
        foregroundCount = (foregroundCount - 1).coerceAtLeast(0)
    }

    fun runOrQueue(open: () -> Unit) {
        runOrQueue(key = null, open = open)
    }

    fun runOrQueue(key: Any?, open: () -> Unit): Boolean {
        val ranNow = reserveOrQueue(key, open)
        if (ranNow) open()
        return ranNow
    }

    @Synchronized
    fun cancel(key: Any) {
        if (pending?.key == key) pending = null
    }

    @Synchronized
    private fun takeIfFreshOnResume(): (() -> Unit)? {
        foregroundCount++
        val queued = pending ?: return null
        pending = null
        return queued.open.takeIf { clock.now() - queued.atMs <= expiryMs }
    }

    @Synchronized
    private fun reserveOrQueue(key: Any?, open: () -> Unit): Boolean {
        if (foregroundCount > 0) return true
        pending = Pending(key, clock.now(), open)
        return false
    }

    companion object {
        const val EXPIRY_MS = 15_000L
    }
}
