package app.receptor.broker.sandbox

import app.receptor.broker.BrokerLog
import app.receptor.broker.commands.CodeRunContext
import app.receptor.broker.commands.CommandAdmission
import app.receptor.broker.connection.CommandLimit
import app.receptor.broker.connection.FrameSender
import app.receptor.broker.connection.SocketCommandStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import receptor.core.Clock
import receptor.core.Exit
import receptor.core.FailureRecorder
import receptor.core.catchAndRecordFailureRethrowingCancellation
import receptor.core.runOrLetRecorderHandleFailure
import receptor.core.sandbox.CodeRunBudget
import receptor.core.sandbox.CodeSandboxLimits
import receptor.core.sandbox.SandboxAssignment
import receptor.core.socket.BoundedLineReader
import receptor.core.socket.SocketPlaces
import receptor.core.wire.CodeAttach
import receptor.core.wire.CodeCommandHello
import receptor.core.wire.Frame
import receptor.core.socket.LineTooLongException
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicBoolean

internal interface CodeAttachInbound<F : Closeable> {
    fun enforceInterface()

    fun readFileDescriptor(): F?
}

internal class AttachedCommandStream(
    val input: InputStream,
    val output: OutputStream,
    private val wakeAndClose: () -> Unit,
) : Closeable {
    private val isClosed = AtomicBoolean(false)

    override fun close() {
        if (isClosed.compareAndSet(false, true)) wakeAndClose()
    }
}

internal class CodeRunAttach<F : Closeable>(
    parentScope: CoroutineScope,
    private val admission: CommandAdmission,
    private val clock: Clock,
    private val connectionId: String,
    private val connectionGrant: String,
    private val callId: String,
    private val assignment: SandboxAssignment,
    private val approvedSlotUid: Int,
    private val isEndpointCurrent: () -> Boolean,
    private val isAssignmentCurrent: () -> Boolean,
    private val slotHome: String,
    timeoutMs: Long,
    private val isHeld: suspend () -> Boolean,
    private val openStream: (F) -> AttachedCommandStream,
    private val onEnd: () -> Unit = {},
    private val holdPollMs: Long = DEFAULT_HOLD_POLL_MS,
    private val places: SocketPlaces = CommandLimit.places,
    private val helloTimeoutMs: Long = CommandLimit.HELLO_TIMEOUT_MS,
    private val recordFailure: FailureRecorder = BrokerLog::recordFailure,
    private val recordEvent: FailureRecorder = BrokerLog::recordEvent,
) : Closeable {
    private val runJob = SupervisorJob(parentScope.coroutineContext[Job])
    private val runScope = CoroutineScope(parentScope.coroutineContext + runJob)
    private val budget = CodeRunBudget(timeoutMs, clock)
    private val closed = AtomicBoolean(false)
    private val streamsLock = Any()
    private val activeStreams = mutableSetOf<AttachedCommandStream>()
    private val runContext = CodeRunContext(
        connectionId = connectionId,
        connectionGrant = connectionGrant,
        callId = callId,
        assignment = assignment,
        slotHome = slotHome,
        isRunLive = ::isActive,
    )

    init {
        require(assignment.uid == approvedSlotUid) { "approved slot uid must match assignment uid" }
        runScope.launch(Dispatchers.IO) { watchBudget() }
    }

    val isActive: Boolean
        get() = !closed.get() && !budget.isExpired() && isEndpointCurrent() && isAssignmentCurrent()

    val budgetLeftMs: Long
        get() = budget.budgetLeftMs()

    fun openCommand(code: Int, callerUid: Int, inbound: CodeAttachInbound<F>): Boolean? {
        if (code != CodeAttach.OPEN_COMMAND_CODE) return null
        if (callerUid != approvedSlotUid) {
            recordFailure("Code command attach refused from unexpected uid")
            return false
        }
        inbound.enforceInterface()
        val fd = inbound.readFileDescriptor()
        if (fd == null) {
            recordFailure("Code command attach refused without descriptor")
            return false
        }
        if (!isActive) {
            closeDescriptor(fd)
            recordFailure("Code command attach refused because the run is not live")
            return false
        }
        val stream = try {
            openStream(fd)
        } catch (e: IOException) {
            closeDescriptor(fd)
            recordFailure("Code command stream open failed")
            return false
        }
        if (!places.tryTake(callerUid)) {
            refuseBusy(stream)
            return true
        }
        val registered = synchronized(streamsLock) {
            if (closed.get() || budget.isExpired()) false else activeStreams.add(stream)
        }
        if (!registered) {
            places.giveBack(callerUid)
            closeStream(stream)
            recordFailure("Code command attach refused because the run ended")
            return false
        }
        runScope.launch(Dispatchers.IO) {
            try {
                handleStream(stream)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SocketCommandStream.recordConnectionEnd(e, recordFailure, recordEvent)
            } finally {
                synchronized(streamsLock) { activeStreams.remove(stream) }
                closeStream(stream)
            }
        }.invokeOnCompletion { places.giveBack(callerUid) }
        return true
    }

    private fun refuseBusy(stream: AttachedCommandStream) {
        recordEvent(CommandLimit.REFUSED_EVENT)
        recordFailure.runOrLetRecorderHandleFailure("Busy answer failed") { stream.output.write(CommandLimit.busyAnswer) }
        closeStream(stream)
    }

    override fun close() {
        val toClose = synchronized(streamsLock) {
            if (!closed.compareAndSet(false, true)) return
            activeStreams.toList().also { activeStreams.clear() }
        }
        runJob.cancel()
        toClose.forEach(::closeStream)
        onEnd()
    }

    private suspend fun watchBudget() {
        while (!closed.get()) {
            val leftMs = budget.budgetLeftMs()
            if (leftMs <= 0L) {
                close()
                return
            }
            delay(minOf(holdPollMs, leftMs))
            val held = recordFailure.catchAndRecordFailureRethrowingCancellation("Code run hold check failed") { isHeld() }
                .getOrDefault(false)
            if (budget.advance(held) <= 0L) {
                close()
                return
            }
        }
    }

    private suspend fun handleStream(stream: AttachedCommandStream) {
        val sender = FrameSender(stream.output)
        val reader = BoundedLineReader(stream.input, CodeSandboxLimits.RUN_FRAME_MAX_BYTES)
        val helloDeadline = runScope.launch {
            delay(helloTimeoutMs)
            closeStream(stream)
        }
        val line = try {
            withContext(Dispatchers.IO) { reader.readLine() }
        } catch (e: LineTooLongException) {
            recordFailure("Code command hello exceeded the line limit")
            sender.send(Frame(Frame.ERR, d = "receptor: command request is too large\n"))
            sender.send(Frame(Frame.EXIT, c = Exit.USAGE))
            return
        } finally {
            helloDeadline.cancel()
        } ?: return
        val hello = try {
            CodeCommandHello.parse(line)
        } catch (e: IllegalArgumentException) {
            recordFailure("Code command hello refused")
            sender.send(Frame(Frame.ERR, d = "receptor: invalid command request\n"))
            sender.send(Frame(Frame.EXIT, c = Exit.USAGE))
            return
        } catch (e: SerializationException) {
            recordFailure("Code command hello refused")
            sender.send(Frame(Frame.ERR, d = "receptor: invalid command request\n"))
            sender.send(Frame(Frame.EXIT, c = Exit.USAGE))
            return
        }
        SocketCommandStream.run(
            readLine = reader::readLine,
            send = sender::send,
            cwd = hello.cwd,
            home = slotHome,
            clock = clock,
            recordFailure = recordFailure,
        ) { io ->
            admission.dispatchCode(hello.argv, runContext, io)
        }
    }

    private fun closeDescriptor(fd: F) {
        recordFailure.runOrLetRecorderHandleFailure("Refused Code attach descriptor close failed") { fd.close() }
    }

    private fun closeStream(stream: AttachedCommandStream) {
        recordFailure.runOrLetRecorderHandleFailure("Code command stream close failed") { stream.close() }
    }

    companion object {
        const val DEFAULT_HOLD_POLL_MS = 1_000L
    }
}
