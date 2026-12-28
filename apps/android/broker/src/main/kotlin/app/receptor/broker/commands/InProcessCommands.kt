package app.receptor.broker.commands

import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import receptor.core.Clip
import receptor.core.Clock
import receptor.core.Exit
import receptor.core.FailureRecorder
import receptor.core.Ids
import receptor.core.cli.Io
import receptor.core.cli.Reason
import receptor.core.cli.ShellAnswered
import receptor.core.mcp.NoShell
import receptor.core.toHex
import receptor.core.wire.PeerInstance
import receptor.shell.ExecOutput
import receptor.shell.ExecResult
import receptor.shell.ExecWait
import receptor.shell.FileRoots
import receptor.shell.Shell
import receptor.shell.ShellFolders
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest

class InProcessCommands(
    private val admission: CommandAdmission,
    private val clock: Clock,
    private val ids: Ids,
    private val recordFailure: FailureRecorder = BrokerLog::recordFailure,
    private val outputLimitBytes: Int = Clip.DEFAULT_LIMIT,
    private val holdPollMs: Long = Shell.HOLD_POLL_MS,
    private val tickMs: Long = Shell.TICK_MS,
) {
    constructor(app: BrokerApp) : this(
        admission = app.commandAdmission,
        clock = app.clock,
        ids = app.ids,
        recordFailure = BrokerLog::recordFailure,
    )

    suspend fun run(
        folders: ShellFolders,
        argv: List<String>,
        stdin: String? = null,
        grant: String,
        callId: String,
        presenter: PeerInstance,
        timeoutMs: Long,
        onTick: suspend (elapsedMs: Long) -> Unit = {},
        held: suspend () -> Boolean = { false },
    ): ExecResult = withContext(Dispatchers.IO) {
        val runId = ExecOutput.createRunId(folders, clock, ids)
        val log = ExecOutput.logFile(folders, runId)
        val startedAtMs = clock.now()
        var exitCode = Exit.SOFTWARE
        var timedOut = false
        try {
            BufferedOutputStream(FileOutputStream(log)).use { output ->
                val io = InProcessIo(output, stdin, folders, clock, recordFailure)
                coroutineScope {
                    val job = launch {
                        exitCode = execute(argv, grant, callId, presenter, folders, io)
                    }
                    try {
                        val finished = ExecWait.await(
                            timeoutMs = timeoutMs,
                            held = held,
                            onTick = onTick,
                            recordFailure = recordFailure,
                            clock = clock,
                            holdPollMs = holdPollMs,
                            tickMs = tickMs,
                        ) { sliceMs ->
                            withTimeoutOrNull(sliceMs) { job.join(); true } ?: false
                        }
                        if (!finished) {
                            timedOut = true
                            job.cancelAndJoin()
                        }
                    } catch (e: CancellationException) {
                        withContext(NonCancellable) { job.cancelAndJoin() }
                        throw e
                    }
                }
                output.flush()
            }
        } catch (e: CancellationException) {
            log.delete()
            throw e
        }
        val code = if (timedOut) Exit.TIMEOUT else exitCode
        ExecOutput.finish(
            exitCode = code,
            log = log,
            durationMs = (clock.now() - startedAtMs).coerceAtLeast(0L),
            timedOut = timedOut,
            recordFailure = recordFailure,
            limit = outputLimitBytes,
        )
    }

    private suspend fun execute(
        argv: List<String>,
        grant: String,
        callId: String,
        presenter: PeerInstance,
        folders: ShellFolders,
        io: Io,
    ): Int = when {
        argv == listOf(CommandAdmission.VERSION_FLAG) -> runCheckedLocal(argv, grant, callId, presenter, io) {
            io.out(CLI_VERSION_LINE)
            Exit.OK
        }
        argv.size >= 2 && argv[0] == FILES_GROUP && argv[1] == HASH_COMMAND -> runCheckedLocal(argv, grant, callId, presenter, io) {
            hashFiles(argv.drop(2), folders, io)
        }
        argv.firstOrNull() == ShellAnswered.JOB_GROUP -> refuseJob(argv, grant, callId, presenter, io)
        else -> admission.dispatch(argv, grant, callId, presenter, io)
    }

    private suspend fun runCheckedLocal(
        argv: List<String>,
        grant: String,
        callId: String,
        presenter: PeerInstance,
        io: Io,
        block: suspend () -> Int,
    ): Int {
        val checked = admission.dispatch(argv, grant, callId, presenter, io, checkLocal = true)
        if (checked != Exit.OK) return checked
        return block()
    }

    private suspend fun refuseJob(
        argv: List<String>,
        grant: String,
        callId: String,
        presenter: PeerInstance,
        io: Io,
    ): Int {
        val checked = admission.checkActiveCaller(argv, grant, callId, presenter, io)
        if (checked != Exit.OK) return checked
        io.err(NoShell.buildRefusalText(NoShell.JOB))
        return Reason.NO_SHELL.exit
    }

    private suspend fun hashFiles(paths: List<String>, folders: ShellFolders, io: Io): Int {
        if (paths.isEmpty()) {
            io.err("receptor files hash: give one or more files\n")
            return Exit.USAGE
        }
        var code = Exit.OK
        for (path in paths) {
            val resolved = FileRoots.resolvePath(path, folders.home, folders.home)
            val target = folders.fileRoots.findInside(resolved)
            if (target == null) {
                io.err("receptor files hash: ${FileRoots.outsideMessage(path)}\n")
                code = Exit.DENIED
                continue
            }
            val hex = try {
                sha256FileHex(target)
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                recordFailure("In-process file hash failed")
                io.err("receptor files hash: $path: ${e.message}\n")
                code = Exit.FAILED
                continue
            }
            io.out("$hex  $path\n")
        }
        return code
    }

    private suspend fun sha256FileHex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(HASH_BUFFER_BYTES)
        FileInputStream(file).use { input ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().toHex()
    }

    companion object {
        const val CLI_VERSION_LINE = "receptor cli 1\n"
        private const val FILES_GROUP = "files"
        private const val HASH_COMMAND = "hash"
        private const val HASH_BUFFER_BYTES = 8 * 1024
    }
}
