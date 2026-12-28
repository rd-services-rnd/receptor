package receptor.server.mcp

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import receptor.core.sandbox.SandboxSlot
import java.io.Closeable
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicBoolean

class SandboxRunPlaces {
    private class Places(count: Int) {
        private val free = Semaphore(count)
        private val frameReaders: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(count)

        fun takeOrNull(): Place? = if (free.tryAcquire()) Place(frameReaders, free::release) else null
    }

    class Place internal constructor(val frameReader: CoroutineDispatcher, private val onRelease: () -> Unit) : Closeable {
        private val isReleased = AtomicBoolean(false)

        override fun close() {
            if (isReleased.compareAndSet(false, true)) onRelease()
        }
    }

    private val runs = SandboxSlot.entries.associateWith { Places(MAX_RUNS_PER_SLOT) }
    private val jobControls = SandboxSlot.entries.associateWith { Places(MAX_JOB_CONTROLS_PER_SLOT) }

    fun takeOrNull(slot: SandboxSlot): Place? = runs.getValue(slot).takeOrNull()

    fun takeForJobControlOrNull(slot: SandboxSlot): Place? = jobControls.getValue(slot).takeOrNull()

    companion object {
        const val MAX_RUNS_PER_SLOT = 12
        const val MAX_JOB_CONTROLS_PER_SLOT = 2
    }
}
