package receptor.core.socket

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.channels.trySendBlocking
import receptor.core.Exit
import receptor.core.cli.CommandFailure
import receptor.core.cli.StdinLimit
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import kotlin.concurrent.thread
import receptor.core.wire.CommandInput

class SocketStdin(private val askForStdin: suspend () -> Unit, private val inbox: ReceiveChannel<CommandInput>) {
    suspend fun readAll(): ByteArray = ByteArrayOutputStream().also { copyFrames(it, StdinLimit.ORDINARY, requireEndFrame = false) }.toByteArray()

    suspend fun copyTo(to: OutputStream, limit: StdinLimit): Long = copyFrames(to, limit, requireEndFrame = true)

    private suspend fun copyFrames(to: OutputStream, limit: StdinLimit, requireEndFrame: Boolean): Long {
        askForStdin()
        var copiedBytes = 0L
        for (frame in inbox) {
            when (frame) {
                is CommandInput.Data -> {
                    val bytes = frame.bytes.getOrThrow()
                    copiedBytes += bytes.size
                    if (copiedBytes > limit.maxBytes) throw CommandFailure(Exit.USAGE, limit.overLimitMessage)
                    to.write(bytes)
                }
                CommandInput.End -> return copiedBytes
                CommandInput.PhotoReady, CommandInput.PhotoSaved, CommandInput.Ignore, is CommandInput.PathKindAnswer -> Unit
            }
        }
        if (requireEndFrame) throw CommandFailure(Exit.USAGE, ENDED_EARLY)
        return copiedBytes
    }

    companion object {
        const val ENDED_EARLY = "stdin ended before the whole file arrived"
        const val FRAMES_IN_FLIGHT = 8

        fun newInbox(): Channel<CommandInput> = Channel(FRAMES_IN_FLIGHT)

        suspend fun <T> withCommandInputPump(
            readLine: () -> String?,
            findInput: (String) -> CommandInput?,
            onReadFailure: () -> Unit,
            use: suspend (ReceiveChannel<CommandInput>) -> T,
        ): T {
            val inbox = newInbox()
            thread(name = "socket-command-input") {
                try {
                    pumpLines(readLine, findInput, inbox)
                } catch (e: IOException) {
                    onReadFailure()
                }
            }
            try {
                return use(inbox)
            } finally {
                inbox.cancel()
            }
        }

        fun pumpLines(readLine: () -> String?, findInput: (String) -> CommandInput?, inbox: SendChannel<CommandInput>) {
            try {
                while (true) {
                    val line = readLine() ?: break
                    val input = findInput(line) ?: continue
                    if (inbox.trySendBlocking(input).isClosed) break
                }
            } finally {
                inbox.close()
            }
        }
    }
}
