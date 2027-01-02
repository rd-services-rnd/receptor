package receptor.core.wire

import kotlinx.serialization.SerializationException
import receptor.core.files.PathKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertFailsWith

class WireInputTest {
    private val inputFailures = mutableListOf<String>()

    @Test fun malformedFrameShapesThrowAtDecode() {
        for (line in listOf("bad", "[]", "{}", """{"t":null}""", """{"t":"exit","c":"bad"}""")) {
            assertFailsWith<SerializationException> { Wire.decodeFrame(line) }
        }
    }

    @Test fun stdinOnlyConsumesInputAndEofAndDefaultsMissingDataToEmpty() {
        assertEquals("hello", stdin("""{"t":"in","d":"aGVsbG8=","c":2}"""))
        assertEquals("", stdin("""{"t":"in"}"""))
        assertEquals("end", stdin("""{"t":"eof","d":"bad"}"""))
        assertEquals("ignored", stdin("""{"t":"out","d":"bad"}"""))
        assertEquals("ignored", stdin("""{"t":"future","d":"bad"}"""))
        assertEquals("Input byte[] should at least have 2 bytes for base64 bytes", assertFailsWith<IllegalArgumentException> {
            stdin("""{"t":"in","d":"%"}""")
        }.message)
        assertEquals(listOf("Invalid stdin encoding"), inputFailures)
    }

    private fun stdin(line: String): String {
        return when (val frame = CommandInput.parse(line, inputFailures::add)) {
            is CommandInput.Data -> String(frame.bytes.getOrThrow(), Charsets.UTF_8)
            CommandInput.End -> "end"
            CommandInput.PhotoReady, CommandInput.PhotoSaved, CommandInput.Ignore -> "ignored"
            is CommandInput.PathKindAnswer -> "path kind"
        }
    }

    @Test fun aPathKindAnswerIsNeverStdin() {
        assertEquals("path kind", stdin("""{"t":"kind","d":"file"}"""))
        assertEquals("path kind", stdin("""{"t":"kind","d":"nonsense"}"""))
    }

    @Test fun aPathKindAnswerNamesOneOfFourKinds() {
        for ((wire, kind) in mapOf("file" to PathKind.FILE, "folder" to PathKind.FOLDER, "missing" to PathKind.MISSING, "other" to PathKind.OTHER)) {
            assertEquals(kind, answer("""{"t":"kind","d":"$wire"}""").getOrThrow())
        }
        assertEquals(emptyList(), inputFailures)
    }

    @Test fun anyOtherPathKindAnswerIsRefusedAndRecorded() {
        val unexpected = listOf("""{"t":"kind"}""", """{"t":"kind","d":""}""", """{"t":"kind","d":"File"}""", """{"t":"kind","d":"directory"}""", """{"t":"kind","d":"present"}""", """{"t":"kind","d":"exists"}""")
        for (line in unexpected) {
            assertFailsWith<IllegalArgumentException> { answer(line).getOrThrow() }
        }
        assertEquals(List(unexpected.size) { "Invalid path kind" }, inputFailures)
    }

    private fun answer(line: String): Result<PathKind> = assertIs<CommandInput.PathKindAnswer>(CommandInput.parse(line, inputFailures::add)).kind
}
