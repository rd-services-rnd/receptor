package app.receptor.broker.connection

import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import app.receptor.broker.BrokerLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withTimeoutOrNull
import receptor.core.Exit
import receptor.core.cli.IoFailure
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import receptor.core.Clock
import receptor.core.FailureRecorder
import receptor.core.catchAndRecordFailure
import receptor.core.cli.Io
import receptor.core.cli.StdinLimit
import receptor.core.files.PathKindResult
import receptor.core.wire.CommandInput
import receptor.core.wire.Frame
import receptor.core.socket.SocketPathKinds
import receptor.core.socket.SocketStdin
import receptor.core.wire.Wire
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.Base64

internal class FrameSender(output: OutputStream) {
    private val writer = output.bufferedWriter()
    private val lock = Mutex()

    suspend fun send(frame: Frame) = lock.withLock {
        withContext(Dispatchers.IO) {
            writer.write(Wire.encode(frame))
            writer.write("\n")
            writer.flush()
        }
    }
}

internal class SocketIo(
    private val send: suspend (Frame) -> Unit,
    private val inbox: ReceiveChannel<CommandInput>,
    override val cwd: String?,
    override val home: String?,
    override val clock: Clock,
    private val recordFailure: FailureRecorder = BrokerLog::recordFailure,
) : Io {
    override suspend fun out(text: String) = send(Frame(Frame.OUT, d = text))
    override suspend fun err(text: String) = send(Frame(Frame.ERR, d = text))

    private val socketStdin = SocketStdin({ send(Frame(Frame.ASK_STDIN)) }, inbox)
    private val socketPathKinds = SocketPathKinds({ send(Frame(Frame.ASK_PATH_KIND, path = it)) }, inbox, recordFailure)

    override suspend fun stdin(): ByteArray = socketStdin.readAll()

    override suspend fun copyStdin(to: OutputStream, limit: StdinLimit): Long = socketStdin.copyTo(to, limit)

    override suspend fun readPathKind(path: String): PathKindResult = socketPathKinds.read(path)

    override suspend fun writeNewFile(path: String, input: java.io.InputStream) {
        send(Frame(Frame.FILE_NEW, path = path))
        val bytes = ByteArray(CHUNK)
        while (true) {
            val count = input.read(bytes)
            if (count < 0) break
            send(Frame(Frame.FILE_DATA, d = Base64.getEncoder().encodeToString(bytes.copyOf(count))))
        }
        send(Frame(Frame.FILE_CLOSE))
        if (readPathKind(path) != PathKindResult.Answered(receptor.core.files.PathKind.FILE)) {
            throw receptor.core.cli.IoFailure(receptor.core.Exit.UNAVAILABLE, "Couldn't save the file")
        }
    }

    override suspend fun writeFile(path: String, data: ByteArray): String {
        send(Frame(Frame.FILE_OPEN, path = path))
        sendBytes(data)
        return resolve(path)
    }

    override suspend fun writePhoto(path: String, data: ByteArray, commit: (() -> Unit) -> Unit): String {
        val resolved = resolve(path)
        var decision = Frame.PHOTO_DISCARD
        try {
            send(Frame(Frame.PHOTO_STAGE, path = path))
            sendBytes(data)
            expectPhotoReply(CommandInput.PhotoReady)
            commit { decision = Frame.PHOTO_COMMIT }
        } finally {
            withContext(NonCancellable) {
                send(Frame(decision))
                if (decision == Frame.PHOTO_COMMIT) expectPhotoReply(CommandInput.PhotoSaved)
            }
        }
        return resolved
    }

    private suspend fun expectPhotoReply(expected: CommandInput) {
        val reply = withTimeoutOrNull(SocketPathKinds.ANSWER_TIMEOUT_MS) { inbox.receiveCatching().getOrNull() }
        if (reply != expected) throw IoFailure(Exit.UNAVAILABLE, "Couldn't confirm the photo was saved.")
    }

    private suspend fun sendBytes(data: ByteArray) {
        var i = 0
        while (i < data.size) {
            val end = minOf(i + CHUNK, data.size)
            send(Frame(Frame.FILE_DATA, d = Base64.getEncoder().encodeToString(data.copyOfRange(i, end))))
            i = end
        }
        send(Frame(Frame.FILE_CLOSE))
    }

    private fun resolve(path: String): String =
        when {
            path.startsWith("/") -> path
            path.startsWith("~/") && home != null -> File(home, path.substring(2)).path
            cwd != null -> File(cwd, path).path
            else -> path
        }

    private companion object {
        const val CHUNK = 48 * 1024
    }
}

internal object SocketCommandStream {
    suspend fun run(
        readLine: () -> String?,
        send: suspend (Frame) -> Unit,
        cwd: String?,
        home: String?,
        clock: Clock,
        recordFailure: FailureRecorder = BrokerLog::recordFailure,
        dispatch: suspend (Io) -> Int,
    ) = SocketStdin.withCommandInputPump(
        readLine,
        { line -> findCommandInput(line, recordFailure) },
        { recordFailure("Socket stdin read failed") },
    ) { inbox ->
        runWithInbox(inbox, send, cwd, home, clock, recordFailure, dispatch)
    }

    suspend fun runWithInbox(
        inbox: ReceiveChannel<CommandInput>,
        send: suspend (Frame) -> Unit,
        cwd: String?,
        home: String?,
        clock: Clock,
        recordFailure: FailureRecorder = BrokerLog::recordFailure,
        dispatch: suspend (Io) -> Int,
    ) {
        val io = SocketIo(send, inbox, cwd, home, clock, recordFailure)
        val code = dispatch(io)
        send(Frame(Frame.EXIT, c = code))
    }

    fun shutdownSoBlockedReaderWakes(pfd: ParcelFileDescriptor) {
        BrokerLog.runOrLetRecorderHandleFailure("Broker socket shutdown failed") {
            Os.shutdown(pfd.fileDescriptor, OsConstants.SHUT_RDWR)
        }
    }

    fun closeQuietly(pfd: ParcelFileDescriptor) {
        BrokerLog.runOrLetRecorderHandleFailure("Broker socket close failed") { pfd.close() }
    }

    fun recordConnectionEnd(failure: Exception, recordFailure: FailureRecorder, recordEvent: FailureRecorder) =
        if (failure is IOException) recordEvent(CONNECTION_ENDED_BY_IO) else recordFailure(CONNECTION_FAILED)

    private const val CONNECTION_FAILED = "Connection failed"
    private const val CONNECTION_ENDED_BY_IO = "Connection ended by an I/O error"

    private fun findCommandInput(line: String, recordFailure: FailureRecorder): CommandInput? =
        recordFailure.catchAndRecordFailure("Socket stdin parsing failed") {
            CommandInput.parse(line, recordFailure)
        }.getOrNull()
}
