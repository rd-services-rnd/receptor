package receptor.core.wire

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import receptor.core.cli.StdinLimit
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import receptor.core.socket.SocketStdin

class SocketStdinPumpTest {
    private val waitMs = 5_000L

    private fun linesOf(vararg lines: String): () -> String? {
        val remaining = ArrayDeque(lines.toList())
        return { remaining.removeFirstOrNull() }
    }

    private fun findKnown(line: String): CommandInput? = when (line) {
        "end" -> CommandInput.End
        "ignore" -> CommandInput.Ignore
        else -> null
    }

    private fun awaitCount(count: AtomicInteger, target: Int) {
        val deadline = System.currentTimeMillis() + waitMs
        while (count.get() < target && System.currentTimeMillis() < deadline) Thread.sleep(10)
    }

    @Test fun pumpLinesSendsEachFoundLineInOrderSkipsOthersAndClosesAtTheEnd() = runTest {
        val inbox = Channel<CommandInput>(Channel.UNLIMITED)
        SocketStdin.pumpLines(linesOf("ignore", "bad", "end"), ::findKnown, inbox)
        assertEquals(listOf(CommandInput.Ignore, CommandInput.End), inbox.toList())
    }

    @Test fun pumpLinesHoldsTheQueuedFramesPlusOneAndStopsWhenTheInboxIsCancelled() {
        val inbox = SocketStdin.newInbox()
        val reads = AtomicInteger()
        val manyLines: () -> String? = { if (reads.incrementAndGet() > 1_000) null else "ignore" }
        val pump = thread(name = "test-pump") { SocketStdin.pumpLines(manyLines, ::findKnown, inbox) }
        try {
            awaitCount(reads, SocketStdin.FRAMES_IN_FLIGHT + 1)
            Thread.sleep(200)
            assertEquals(SocketStdin.FRAMES_IN_FLIGHT + 1, reads.get())
        } finally {
            inbox.cancel()
            pump.join(waitMs)
        }
        assertFalse(pump.isAlive)
        assertEquals(SocketStdin.FRAMES_IN_FLIGHT + 1, reads.get())
    }

    @Test fun pumpLinesClosesTheInboxWhenReadingFails() = runTest {
        val inbox = Channel<CommandInput>(Channel.UNLIMITED)
        var reads = 0
        val failing: () -> String? = { if (reads++ == 0) "end" else throw IOException("synthetic") }
        assertFailsWith<IOException> { SocketStdin.pumpLines(failing, ::findKnown, inbox) }
        assertEquals(listOf<CommandInput>(CommandInput.End), inbox.toList())
        assertTrue(inbox.isClosedForReceive)
    }

    @Test fun withCommandInputPumpCarriesManyMoreFramesThanItQueuesThroughToCopyTo() = runBlocking {
        val data = ByteArray(40 * 32 * 1024 + 7) { (it % 241).toByte() }
        val sink = ByteArrayOutputStream()
        val copied = SocketStdin.withCommandInputPump(StdinFrames.readerOf(StdinFrames.linesLikeTheCli(data)), StdinFrames::findInput, { error("read failed") }) { inbox ->
            SocketStdin({}, inbox).copyTo(sink, StdinLimit.UPDATE_APK)
        }
        assertEquals(data.size.toLong(), copied)
        assertContentEquals(data, sink.toByteArray())
    }

    @Test fun withCommandInputPumpStopsItsReaderWhenTheBlockEndsWithFramesUnread() = runBlocking {
        val reads = AtomicInteger()
        val reader = AtomicReference<Thread>()
        val manyLines: () -> String? = {
            reader.set(Thread.currentThread())
            if (reads.incrementAndGet() > 1_000) null else "ignore"
        }
        SocketStdin.withCommandInputPump(manyLines, ::findKnown, { error("read failed") }) { awaitCount(reads, SocketStdin.FRAMES_IN_FLIGHT + 1) }
        reader.get().join(waitMs)
        assertFalse(reader.get().isAlive)
        assertTrue(reads.get() <= SocketStdin.FRAMES_IN_FLIGHT + 2, "reads ${reads.get()}")
    }

    @Test fun withCommandInputPumpReportsAReadFailureAndClosesTheInbox() = runBlocking {
        val failures = AtomicInteger()
        val failing: () -> String? = { throw IOException("synthetic") }
        val received = SocketStdin.withCommandInputPump(failing, ::findKnown, { failures.incrementAndGet() }) { inbox -> inbox.toList() }
        assertEquals(emptyList(), received)
        awaitCount(failures, 1)
        assertEquals(1, failures.get())
    }
}
