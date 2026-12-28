package receptor.core.gateway

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ReplyCreditTest {
    private val window = GatewayReply.REPLY_WINDOW_BYTES
    private val frame = 256L * 1024

    @Test fun `the first window may be sent without any credit`() = runTest {
        val credit = ReplyCredit()
        var sent = 0L
        val sender = launch { while (sent < window) { credit.take(frame); sent += frame } }
        advanceUntilIdle()
        assertTrue(sender.isCompleted)
        assertEquals(window, sent)
    }

    @Test fun `the sender waits once a window is unacknowledged and goes on when credit comes`() = runTest {
        val credit = ReplyCredit()
        var sent = 0L
        val sender = launch { repeat(8) { credit.take(frame); sent += frame } }
        advanceUntilIdle()
        assertEquals(window, sent)
        assertFalse(sender.isCompleted)
        credit.grant(frame)
        advanceUntilIdle()
        assertEquals(window + frame, sent)
        credit.grant(3 * frame)
        advanceUntilIdle()
        assertEquals(window + 4 * frame, sent)
        assertTrue(sender.isCompleted)
    }

    @Test fun `a frame may take the sender past the window by its own size, and then it waits`() = runTest {
        val credit = ReplyCredit()
        var sent = 0L
        val sender = launch { repeat(3) { credit.take(window - 1); sent += window - 1 } }
        advanceUntilIdle()
        assertEquals(2 * (window - 1), sent)
        assertFalse(sender.isCompleted)
        credit.grant(2 * window)
        advanceUntilIdle()
        assertTrue(sender.isCompleted)
    }

    @Test fun `credit that comes before it is needed is kept`() = runTest {
        val credit = ReplyCredit()
        credit.grant(window)
        var sent = 0L
        launch { repeat(8) { credit.take(frame); sent += frame } }
        advanceUntilIdle()
        assertEquals(2 * window, sent)
    }

    @Test fun `a sender that waits for credit that never comes ends when it is cancelled`() = runTest {
        val credit = ReplyCredit()
        val sender = launch { while (true) credit.take(frame) }
        advanceUntilIdle()
        assertFalse(sender.isCompleted)
        sender.cancel()
        advanceUntilIdle()
        assertTrue(sender.isCancelled)
    }

    @Test fun `text is taken by its UTF-8 bytes`() = runTest {
        val credit = ReplyCredit()
        var sent = 0
        val sender = launch { repeat(10) { credit.takeText("é".repeat(window.toInt() / 4)); sent++ } }
        advanceUntilIdle()
        assertEquals(2, sent)
        assertFalse(sender.isCompleted)
        sender.cancel()
    }
}
