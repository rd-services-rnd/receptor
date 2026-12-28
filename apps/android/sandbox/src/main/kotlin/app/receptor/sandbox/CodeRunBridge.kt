package app.receptor.sandbox

import android.net.LocalServerSocket
import android.net.LocalSocket
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.RemoteException
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import receptor.core.Exit
import receptor.core.FailureRecorder
import receptor.core.Ids
import receptor.core.catchAndRecordFailureRethrowingCancellation
import receptor.core.runOrLetRecorderHandleFailure
import receptor.core.wire.CodeAttach
import receptor.core.wire.Frame
import receptor.core.wire.Wire
import receptor.shell.RunAttribution
import receptor.shell.SandboxRunBinding
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

internal class CodeRunBridgeCore<S : Closeable, D : Closeable>(
    private val scope: CoroutineScope,
    val socketName: String,
    val attribution: RunAttribution,
    private val dupDescriptor: (S) -> D?,
    private val openCommand: (D) -> Boolean,
    private val writeUnavailable: (S, String) -> Unit,
    private val stopListener: () -> Unit,
    private val unlinkDeath: () -> Unit,
    private val attachTimeoutMs: Long = CodeAttach.TIMEOUT_MS,
    private val recordFailure: FailureRecorder,
) : Closeable {
    private val closed = AtomicBoolean(false)
    private val controlLock = Any()
    private var cancelRun: (() -> Unit)? = null
    private var hostDead = false

    fun toRunBinding() = SandboxRunBinding(
        extraVariables = mapOf(Wire.SOCKET_VARIABLE to Wire.toSocketVariableValue(socketName)),
        cancelOnStreamLoss = true,
        onProcessStarted = attribution::bindProcess,
        onControlReady = ::onControlReady,
    )

    fun onHostDied() {
        val cancel = synchronized(controlLock) {
            hostDead = true
            cancelRun
        }
        close()
        cancel?.invoke()
    }

    suspend fun handleAccepted(peerUid: Int, peerPid: Int, socket: S) {
        socket.use { accepted ->
            if (!attribution.admits(peerUid, peerPid)) {
                recordFailure("Sandbox command peer refused")
                return
            }
            val duplicate = dupDescriptor(accepted)
            if (duplicate == null) {
                recordFailure("Run CLI descriptor dup failed")
                writeUnavailableQuietly(accepted)
                return
            }
            val worker = scope.async(Dispatchers.IO) {
                try {
                    recordFailure.catchAndRecordFailureRethrowingCancellation("Broker socket attachment failed") {
                        openCommand(duplicate)
                    }.getOrDefault(false)
                } finally {
                    recordFailure.runOrLetRecorderHandleFailure("Forwarded run CLI descriptor close failed") { duplicate.close() }
                }
            }
            val attached = withTimeoutOrNull(attachTimeoutMs) { worker.await() }
            if (attached != true) {
                if (attached == null) {
                    worker.cancel()
                    recordFailure("Broker socket attachment timed out")
                } else {
                    recordFailure("Broker socket attachment failed")
                }
                writeUnavailableQuietly(accepted)
            }
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        attribution.end()
        recordFailure.runOrLetRecorderHandleFailure("Attach binder unlink failed") { unlinkDeath() }
        recordFailure.runOrLetRecorderHandleFailure("Run CLI listener close failed") { stopListener() }
    }

    private fun writeUnavailableQuietly(socket: S) {
        recordFailure.runOrLetRecorderHandleFailure("CLI refusal frame write failed") {
            writeUnavailable(socket, ATTACH_REFUSED_MESSAGE)
        }
    }

    private fun onControlReady(cancel: () -> Unit) {
        val alreadyDead = synchronized(controlLock) {
            cancelRun = cancel
            hostDead
        }
        if (alreadyDead) cancel()
    }

    companion object {
        const val ATTACH_REFUSED_MESSAGE = "the Receptor broker app refused the connection"
    }
}

internal class CodeRunBridge private constructor(
    private val core: CodeRunBridgeCore<LocalSocket, ParcelFileDescriptor>,
) : Closeable {
    fun toRunBinding(): SandboxRunBinding = core.toRunBinding()

    override fun close() = core.close()

    companion object {
        private const val RUN_SOCKET_TOKEN_BYTES = 12
        private const val THREAD_NAME = "code-run-cli"

        fun start(
            slotSocketName: String,
            ids: Ids,
            scope: CoroutineScope,
            attach: IBinder,
            recordFailure: FailureRecorder,
            recordEvent: FailureRecorder,
        ): CodeRunBridge? {
            val socketName = "$slotSocketName.run.${ids.token(RUN_SOCKET_TOKEN_BYTES)}"
            val server = try {
                LocalServerSocket(socketName)
            } catch (e: IOException) {
                recordFailure("Run CLI listener bind failed")
                return null
            }
            val running = AtomicBoolean(true)
            var coreRef: CodeRunBridgeCore<LocalSocket, ParcelFileDescriptor>? = null
            val recipient = IBinder.DeathRecipient { coreRef?.onHostDied() }
            try {
                attach.linkToDeath(recipient, 0)
            } catch (e: RemoteException) {
                recordFailure("Attach binder death link failed")
                closeServer(server, recordFailure)
                return null
            }
            val core = CodeRunBridgeCore<LocalSocket, ParcelFileDescriptor>(
                scope = scope,
                socketName = socketName,
                attribution = RunAttribution(Process.myUid()),
                dupDescriptor = { socket ->
                    try {
                        ParcelFileDescriptor.dup(socket.fileDescriptor)
                    } catch (e: IOException) {
                        null
                    }
                },
                openCommand = { pfd -> transactOpenCommand(attach, pfd, recordFailure) },
                writeUnavailable = ::writeUnavailableFrames,
                stopListener = {
                    running.set(false)
                    closeServer(server, recordFailure)
                },
                unlinkDeath = { attach.unlinkToDeath(recipient, 0) },
                recordFailure = recordFailure,
            )
            coreRef = core
            if (!attach.isBinderAlive) {
                core.close()
                return null
            }
            val thread = Thread({
                while (running.get()) {
                    val accepted = try {
                        server.accept()
                    } catch (e: IOException) {
                        if (running.get()) recordFailure("Run CLI connection acceptance failed")
                        else recordEvent("Run CLI listener stopped")
                        break
                    }
                    scope.launch(Dispatchers.IO) {
                        try {
                            val credentials = accepted.peerCredentials
                            core.handleAccepted(credentials.uid, credentials.pid, accepted)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            recordFailure("Run CLI connection failed")
                            recordFailure.runOrLetRecorderHandleFailure("Run CLI socket close failed") { accepted.close() }
                        }
                    }
                }
            }, THREAD_NAME)
            thread.isDaemon = true
            thread.start()
            return CodeRunBridge(core)
        }

        private fun transactOpenCommand(attach: IBinder, pfd: ParcelFileDescriptor, recordFailure: FailureRecorder): Boolean {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            return try {
                data.writeInterfaceToken(CodeAttach.DESCRIPTOR)
                data.writeFileDescriptor(pfd.fileDescriptor)
                if (!attach.transact(CodeAttach.OPEN_COMMAND_CODE, data, reply, 0)) return false
                reply.readException()
                reply.readInt() == CodeAttach.ACCEPTED
            } catch (e: RemoteException) {
                recordFailure("Attach binder transaction failed")
                false
            } finally {
                data.recycle()
                reply.recycle()
            }
        }

        private fun writeUnavailableFrames(socket: LocalSocket, message: String) {
            val writer = socket.outputStream.bufferedWriter()
            writer.write(Wire.encode(Frame(Frame.ERR, d = "receptor: $message\n")))
            writer.write("\n")
            writer.write(Wire.encode(Frame(Frame.EXIT, c = Exit.UNAVAILABLE)))
            writer.write("\n")
            writer.flush()
        }

        private fun closeServer(server: LocalServerSocket, recordFailure: FailureRecorder) {
            try {
                Os.shutdown(server.fileDescriptor, OsConstants.SHUT_RDWR)
            } catch (e: ErrnoException) {
                recordFailure("Run CLI listener shutdown failed")
            }
            recordFailure.runOrLetRecorderHandleFailure("Run CLI listener close failed") { server.close() }
        }
    }
}
