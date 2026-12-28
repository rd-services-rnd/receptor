package receptor.core.screen

import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import receptor.core.Exit
import receptor.core.cli.CommandFailure
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith

class PinTypingHoldTest {
    private val typingMs = 600L

    @Test fun `a screen read started during typing waits until typing has settled`() = runTest {
        val lock = PinTypingHold()
        launch { lock.holdWhileTyping { delay(typingMs) } }
        delay(1)
        val readAt = async { lock.holdWhileReading { currentTime } }
        assertEquals(typingMs + PinTypingHold.SETTLE_MS, readAt.await())
    }

    @Test fun `typing waits for a screen read already under way`() = runTest {
        val lock = PinTypingHold()
        val readMs = 400L
        launch { lock.holdWhileReading { delay(readMs) } }
        delay(1)
        val typedAt = async { lock.holdWhileTyping { currentTime } }
        assertEquals(readMs, typedAt.await())
    }

    @Test fun `typing that fails still holds reads back until the screen has settled`() = runTest {
        val lock = PinTypingHold()
        launch { assertFailsWith<IllegalStateException> { lock.holdWhileTyping { delay(typingMs); error("typing failed") } } }
        delay(1)
        val readAt = async { lock.holdWhileReading { currentTime } }
        assertEquals(typingMs + PinTypingHold.SETTLE_MS, readAt.await())
    }

    @Test fun `an act started during typing waits until typing has settled`() = runTest {
        val lock = PinTypingHold()
        launch { lock.holdWhileTyping { delay(typingMs) } }
        delay(1)
        val actedAt = async { lock.holdWhileActing("com.bank", { "com.bank" }) { currentTime } }
        assertEquals(typingMs + PinTypingHold.SETTLE_MS, actedAt.await())
    }

    @Test fun `an act adds no settle time of its own`() = runTest {
        val lock = PinTypingHold()
        val actMs = 100L
        launch { lock.holdWhileActing("com.bank", { "com.bank" }) { delay(actMs) } }
        delay(1)
        val typedAt = async { lock.holdWhileTyping { currentTime } }
        assertEquals(actMs, typedAt.await())
    }

    @Test fun `an act whose app changed while it waited is not dispatched`() = runTest {
        val lock = PinTypingHold()
        var front = "com.bank"
        var acted = false
        launch { lock.holdWhileTyping { delay(typingMs); front = "com.android.settings" } }
        delay(1)
        val failure = assertFailsWith<CommandFailure> { lock.holdWhileActing("com.bank", { front }) { acted = true } }
        assertEquals(Exit.RETRY_LATER, failure.code)
        assertFalse(acted)
    }
}
