package receptor.core.screen

import receptor.core.Exit
import receptor.core.cli.CommandFailure
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class PinTypingHold {
    private val mutex = Mutex()

    suspend fun <T> holdWhileTyping(typing: suspend () -> T): T = mutex.withLock {
        try {
            typing()
        } finally {
            withContext(NonCancellable) { delay(SETTLE_MS) }
        }
    }

    suspend fun <T> holdWhileReading(reading: suspend () -> T): T = mutex.withLock { reading() }

    suspend fun <T> holdWhileActing(admittedPkg: String?, readPkgNow: suspend () -> String?, acting: suspend () -> T): T = mutex.withLock {
        if (readPkgNow() != admittedPkg) throw CommandFailure(Exit.RETRY_LATER, "the screen changed while this waited; nothing was done")
        acting()
    }

    companion object {
        const val SETTLE_MS = 2_000L
    }
}
