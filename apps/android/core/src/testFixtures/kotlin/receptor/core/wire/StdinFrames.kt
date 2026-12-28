package receptor.core.wire

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.channels.produce
import java.util.Base64
import receptor.core.socket.SocketStdin

object StdinFrames {
    private const val CLI_CHUNK_BYTES = 32 * 1024

    fun linesLikeTheCli(data: ByteArray): Sequence<String> = dataLinesLikeTheCli(data) + endLine()

    fun linesCutBeforeTheEnd(data: ByteArray): Sequence<String> = dataLinesLikeTheCli(data)

    fun readerOf(lines: Sequence<String>): () -> String? {
        val remaining = lines.iterator()
        return { if (remaining.hasNext()) remaining.next() else null }
    }

    fun findInput(line: String): CommandInput = CommandInput.parse(line) { message -> error(message) }

    private fun dataLinesLikeTheCli(data: ByteArray): Sequence<String> =
        (data.indices step CLI_CHUNK_BYTES).asSequence()
            .map { start -> dataLine(data.copyOfRange(start, minOf(start + CLI_CHUNK_BYTES, data.size))) }

    fun zeroLinesLikeTheCli(totalBytes: Long): Sequence<String> {
        val fullLine = dataLine(ByteArray(CLI_CHUNK_BYTES))
        val tailBytes = (totalBytes % CLI_CHUNK_BYTES).toInt()
        return generateSequence { fullLine }.take((totalBytes / CLI_CHUNK_BYTES).toInt()) +
            listOfNotNull(tailBytes.takeIf { it > 0 }?.let { dataLine(ByteArray(it)) }) + endLine()
    }

    fun CoroutineScope.inboxOf(lines: Sequence<String>): ReceiveChannel<CommandInput> = produce(capacity = SocketStdin.FRAMES_IN_FLIGHT) {
        lines.forEach { send(findInput(it)) }
    }

    private fun dataLine(chunk: ByteArray) = Wire.encode(Frame(Frame.STDIN_DATA, d = Base64.getEncoder().encodeToString(chunk)))

    private fun endLine() = Wire.encode(Frame(Frame.STDIN_END))
}
