package receptor.core.wire

import kotlinx.coroutines.test.runTest
import receptor.core.Exit
import receptor.core.cli.CommandFailure
import receptor.core.cli.StdinLimit
import receptor.core.socket.SocketStdin
import receptor.core.wire.StdinFrames.inboxOf
import receptor.core.wire.StdinFrames.linesLikeTheCli
import receptor.core.wire.StdinFrames.zeroLinesLikeTheCli
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SocketStdinTest {
    private val sixteenMegabytes = 16L * 1024 * 1024
    private val oneHundredTwentyEightMegabytes = 128L * 1024 * 1024

    private class CountingSink : OutputStream() {
        var bytes = 0L
        override fun write(b: Int) { bytes++ }
        override fun write(b: ByteArray, off: Int, len: Int) { bytes += len }
    }

    @Test fun readAllAsksOnceAndReturnsEveryByteUpToTheEnd() = runTest {
        val data = ByteArray(100_000) { (it % 251).toByte() }
        var asks = 0
        val stdin = SocketStdin({ asks++ }, backgroundScope.inboxOf(linesLikeTheCli(data)))
        assertContentEquals(data, stdin.readAll())
        assertEquals(1, asks)
    }

    @Test fun readAllIgnoresFramesThatAreNotStdin() = runTest {
        val lines = sequenceOf(Wire.encode(Frame(Frame.OUT, d = "x"))) + linesLikeTheCli(byteArrayOf(1, 2, 3))
        assertContentEquals(byteArrayOf(1, 2, 3), SocketStdin({}, backgroundScope.inboxOf(lines)).readAll())
    }

    @Test fun readAllNeverTakesAPathKindAnswerForStdin() = runTest {
        val answer = Wire.encode(Frame(Frame.PATH_KIND, d = Wire.PATH_KIND_FILE))
        val lines = sequenceOf(answer) + linesLikeTheCli(byteArrayOf(1, 2, 3)).let { it.take(1) + sequenceOf(answer) + it.drop(1) }
        assertContentEquals(byteArrayOf(1, 2, 3), SocketStdin({}, backgroundScope.inboxOf(lines)).readAll())
    }

    @Test fun copyToNeverTakesAPathKindAnswerForStdin() = runTest {
        val answer = Wire.encode(Frame(Frame.PATH_KIND, d = Wire.PATH_KIND_FOLDER))
        val lines = sequenceOf(answer) + linesLikeTheCli(byteArrayOf(7, 8)).let { it.take(1) + sequenceOf(answer) + it.drop(1) }
        val sink = ByteArrayOutputStream()
        assertEquals(2L, SocketStdin({}, backgroundScope.inboxOf(lines)).copyTo(sink, StdinLimit.UPDATE_APK))
        assertContentEquals(byteArrayOf(7, 8), sink.toByteArray())
    }

    @Test fun readAllAcceptsExactlySixteenMegabytes() = runTest {
        val stdin = SocketStdin({}, backgroundScope.inboxOf(zeroLinesLikeTheCli(sixteenMegabytes)))
        assertEquals(sixteenMegabytes, stdin.readAll().size.toLong())
    }

    @Test fun readAllRefusesStdinOverSixteenMegabytes() = runTest {
        val stdin = SocketStdin({}, backgroundScope.inboxOf(zeroLinesLikeTheCli(sixteenMegabytes + 1)))
        val failure = assertFailsWith<CommandFailure> { stdin.readAll() }
        assertEquals(Exit.USAGE, failure.code)
        assertEquals("stdin is over 16 MB", failure.message)
    }

    @Test fun copyToWritesEveryByteAndReturnsTheCount() = runTest {
        val data = ByteArray(100_000) { (it % 249).toByte() }
        val sink = ByteArrayOutputStream()
        var asks = 0
        val stdin = SocketStdin({ asks++ }, backgroundScope.inboxOf(linesLikeTheCli(data)))
        assertEquals(data.size.toLong(), stdin.copyTo(sink, StdinLimit.UPDATE_APK))
        assertContentEquals(data, sink.toByteArray())
        assertEquals(1, asks)
    }

    @Test fun copyToAcceptsAnUpdateOfExactlyOneHundredTwentyEightMegabytes() = runTest {
        val sink = CountingSink()
        val stdin = SocketStdin({}, backgroundScope.inboxOf(zeroLinesLikeTheCli(oneHundredTwentyEightMegabytes)))
        assertEquals(oneHundredTwentyEightMegabytes, stdin.copyTo(sink, StdinLimit.UPDATE_APK))
        assertEquals(oneHundredTwentyEightMegabytes, sink.bytes)
    }

    @Test fun copyToRefusesAnUpdateOverOneHundredTwentyEightMegabytesBeforeWritingThePart() = runTest {
        val sink = CountingSink()
        val stdin = SocketStdin({}, backgroundScope.inboxOf(zeroLinesLikeTheCli(oneHundredTwentyEightMegabytes + 1)))
        val failure = assertFailsWith<CommandFailure> { stdin.copyTo(sink, StdinLimit.UPDATE_APK) }
        assertEquals(Exit.USAGE, failure.code)
        assertEquals("the update file is over 128 MB", failure.message)
        assertEquals(oneHundredTwentyEightMegabytes, sink.bytes)
    }

    @Test fun readAllReturnsWhatArrivedWhenTheStreamClosesBeforeItsEndFrame() = runTest {
        val lines = StdinFrames.linesCutBeforeTheEnd(byteArrayOf(1, 2, 3))
        assertContentEquals(byteArrayOf(1, 2, 3), SocketStdin({}, backgroundScope.inboxOf(lines)).readAll())
    }

    @Test fun copyToRefusesAStreamThatClosesBeforeItsEndFrame() = runTest {
        val lines = StdinFrames.linesCutBeforeTheEnd(ByteArray(100_000))
        val failure = assertFailsWith<CommandFailure> { SocketStdin({}, backgroundScope.inboxOf(lines)).copyTo(CountingSink(), StdinLimit.UPDATE_APK) }
        assertEquals(Exit.USAGE, failure.code)
        assertEquals(SocketStdin.ENDED_EARLY, failure.message)
    }
}
