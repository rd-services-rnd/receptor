package receptor.core.wire

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import receptor.core.files.PathKind
import receptor.core.files.PathKindResult
import receptor.core.socket.SocketPathKinds
import receptor.core.socket.SocketStdin
import receptor.core.wire.StdinFrames.inboxOf
import receptor.core.wire.StdinFrames.linesLikeTheCli
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class SocketPathKindsTest {
    private val failures = mutableListOf<String>()

    private fun answerLine(name: String?) = Wire.encode(Frame(Frame.PATH_KIND, d = name))

    @Test fun readAsksOnceWithThePathAndReturnsTheKindTheCliAnswers() = runTest {
        for ((name, kind) in mapOf(Wire.PATH_KIND_FILE to PathKind.FILE, Wire.PATH_KIND_FOLDER to PathKind.FOLDER, Wire.PATH_KIND_MISSING to PathKind.MISSING, Wire.PATH_KIND_OTHER to PathKind.OTHER)) {
            val asked = mutableListOf<String>()
            val pathKinds = SocketPathKinds({ asked += it }, backgroundScope.inboxOf(sequenceOf(answerLine(name))), failures::add)
            assertEquals(PathKindResult.Answered(kind), pathKinds.read("/data/report.pdf"))
            assertEquals(listOf("/data/report.pdf"), asked)
            assertEquals(emptyList(), failures)
        }
    }

    @Test fun readAnswersEachQuestionFromTheNextAnswer() = runTest {
        val pathKinds = SocketPathKinds({}, backgroundScope.inboxOf(sequenceOf(answerLine(Wire.PATH_KIND_FILE), answerLine(Wire.PATH_KIND_MISSING))), failures::add)
        assertEquals(PathKindResult.Answered(PathKind.FILE), pathKinds.read("/a"))
        assertEquals(PathKindResult.Answered(PathKind.MISSING), pathKinds.read("/b"))
    }

    @Test fun readSkipsFramesThatAreNotTheAnswer() = runTest {
        val lines = sequenceOf(Wire.encode(Frame(Frame.OUT, d = "x"))) + linesLikeTheCli(byteArrayOf(1, 2, 3)) + sequenceOf(answerLine(Wire.PATH_KIND_FOLDER))
        assertEquals(PathKindResult.Answered(PathKind.FOLDER), SocketPathKinds({}, backgroundScope.inboxOf(lines), failures::add).read("/data"))
    }

    @Test fun readTreatsAnAnswerItDoesNotKnowAsMissing() = runTest {
        for (name in listOf(null, "", "File", "directory", "present", "exists")) {
            val inbox = Channel<CommandInput>(Channel.UNLIMITED).apply { trySend(CommandInput.parse(answerLine(name)) {}) }
            assertEquals(PathKindResult.Answered(PathKind.MISSING), SocketPathKinds({}, inbox, failures::add).read("/data"), "answer $name")
        }
    }

    @Test fun readSaysNoAnswerWhenTheStreamClosesBeforeAnAnswer() = runTest {
        assertEquals(PathKindResult.Unanswered, SocketPathKinds({}, backgroundScope.inboxOf(emptySequence()), failures::add).read("/data"))
        assertEquals(listOf("Command stream closed before a path kind answer"), failures)
    }

    @Test fun readSaysNoAnswerWhenNothingEverAnswers() = runTest {
        val silentInbox = Channel<CommandInput>()
        assertEquals(PathKindResult.Unanswered, SocketPathKinds({}, silentInbox, failures::add).read("/data"))
        assertEquals(SocketPathKinds.ANSWER_TIMEOUT_MS, currentTime)
        assertEquals(listOf("Path kind answer timed out"), failures)
    }

    @Test fun readStillAnswersJustBeforeTheTimeout() = runTest {
        val slowInbox = Channel<CommandInput>()
        backgroundScope.launch {
            delay(SocketPathKinds.ANSWER_TIMEOUT_MS - 1)
            slowInbox.send(CommandInput.parse(answerLine(Wire.PATH_KIND_FILE)) {})
        }
        assertEquals(PathKindResult.Answered(PathKind.FILE), SocketPathKinds({}, slowInbox, failures::add).read("/data"))
        assertEquals(emptyList(), failures)
    }

    @Test fun readThroughThePumpKeepsAnAnswerAndTheStdinThatFollowsApart() = runBlocking {
        val lines = sequenceOf(answerLine(Wire.PATH_KIND_FILE)) + linesLikeTheCli(byteArrayOf(4, 5, 6))
        val (kind, stdin) = SocketStdin.withCommandInputPump(StdinFrames.readerOf(lines), StdinFrames::findInput, { error("read failed") }) { inbox ->
            SocketPathKinds({}, inbox, failures::add).read("/data") to SocketStdin({}, inbox).readAll()
        }
        assertEquals(PathKindResult.Answered(PathKind.FILE), kind)
        assertContentEquals(byteArrayOf(4, 5, 6), stdin)
    }
}
