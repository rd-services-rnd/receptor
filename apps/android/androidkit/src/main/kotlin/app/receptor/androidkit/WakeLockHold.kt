package app.receptor.androidkit

import android.content.Context
import android.os.PowerManager

class WakeLockHold internal constructor(
    private val nowMs: () -> Long,
    private val isHeld: () -> Boolean,
    private val acquire: (Long) -> Unit,
    private val release: () -> Unit,
) {
    constructor(context: Context) : this(
        context.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)
            .apply { setReferenceCounted(false) },
    )

    private constructor(lock: PowerManager.WakeLock) : this(
        android.os.SystemClock::elapsedRealtime, lock::isHeld, lock::acquire, lock::release,
    )

    private var deadlineMs = 0L
    private var count = 0

    @Synchronized
    fun begin(timeoutMs: Long) {
        val requiredMs = nowMs() + timeoutMs
        if (count == 0 || requiredMs > deadlineMs || !isHeld()) {
            acquire(timeoutMs)
            deadlineMs = requiredMs
        }
        count++
    }

    @Synchronized
    fun end() {
        if (count > 0 && --count == 0) releaseAll()
    }

    @Synchronized
    fun releaseAll() {
        count = 0
        deadlineMs = 0L
        if (isHeld()) release()
    }

    private companion object {
        const val WAKE_LOCK_TAG = "receptor:exec"
    }
}
