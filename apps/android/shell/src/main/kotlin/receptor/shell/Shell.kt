package receptor.shell

import receptor.core.runOrLetRecorderHandleFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import receptor.core.Clock
import receptor.core.Exit
import receptor.core.Ids
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

data class ShellConfig(
    val shell: String,
    val home: File,
    val tmp: File,
    val path: String,
    val extraEnv: Map<String, String> = emptyMap(),
    val setsid: String? = "setsid",
    val kill: String = "kill",
    val restoreBundledBinaries: () -> Unit = {},
) {
    val folders = ShellFolders(home, tmp)
}

class JobInfo(val id: String, val dir: File) {
    val log get() = File(dir, LOG_NAME)

    companion object {
        private const val ID_PREFIX = "j"
        private const val LOG_NAME = "log"

        fun buildId(ids: Ids): String = ID_PREFIX + ids.short()

        fun isId(id: String): Boolean = id.startsWith(ID_PREFIX) && Ids.isShort(id.removePrefix(ID_PREFIX))

        fun isLogPath(path: String, id: String): Boolean {
            if (path.any(Char::isISOControl)) return false
            val log = File(path).toPath()
            return log.isAbsolute && log == log.normalize() && log.endsWith(File(ShellFolders.JOBS_PATH, id).resolve(LOG_NAME).toPath())
        }
    }
}

class ExecResult(
    val exitCode: Int,
    val output: String,
    val truncated: Boolean,
    val outputPath: String?,
    val durationMs: Long,
    val timedOut: Boolean,
)

class Shell(
    private val config: ShellConfig,
    private val ids: Ids,
    private val regularFiles: RegularFileOpener = RegularFileOpener.CHECK_THEN_OPEN,
    private val recordFailure: receptor.core.FailureRecorder,
) {

    private val clock = Clock(System::currentTimeMillis)

    val fileRoots: FileRoots = config.folders.fileRoots

    suspend fun run(
        cmd: String,
        env: Map<String, String>,
        timeoutMs: Long,
        cwd: File? = null,
        onTick: suspend (elapsedMs: Long) -> Unit = {},
        held: suspend () -> Boolean = { false },
        onProcessStarted: (RunProcess) -> Unit = {},
    ): ExecResult = withContext(Dispatchers.IO) {
        val id = ExecOutput.createRunId(config.folders, clock, ids)
        val log = ExecOutput.logFile(config.folders, id)
        val pidFile = File(config.tmp, ".pid-$id")
        val process = start(cmd, env, cwd ?: config.home, log, pidFile)
        try {
            withRunProcess(process, pidFile, onProcessStarted) { runProcess ->
                awaitResult(process, log, timeoutMs, onTick, held) { killGroup(process, pidFile, runProcess.leaderPid) }
            }
        } finally {
            pidFile.delete()
        }
    }

    private suspend fun awaitResult(
        process: Process,
        log: File,
        timeoutMs: Long,
        onTick: suspend (elapsedMs: Long) -> Unit,
        held: suspend () -> Boolean,
        kill: suspend () -> Unit,
    ): ExecResult {
        val started = clock.now()
        val timedOut = !awaitProcess(process, timeoutMs, held, onTick)
        if (timedOut) kill()
        val code = if (timedOut) Exit.TIMEOUT else process.exitValue()
        return ExecOutput.finish(code, log, clock.now() - started, timedOut, regularFiles, recordFailure)
    }

    private suspend fun awaitProcess(
        process: Process,
        timeoutMs: Long,
        held: suspend () -> Boolean,
        onTick: suspend (elapsedMs: Long) -> Unit = {},
    ): Boolean = ExecWait.await(timeoutMs, held, onTick, recordFailure, clock) { slice ->
        runInterruptible { process.waitFor(slice, TimeUnit.MILLISECONDS) }
    }

    fun startJob(
        cmd: String,
        env: Map<String, String>,
        timeoutMs: Long,
        cwd: File?,
        scope: CoroutineScope,
        held: suspend () -> Boolean = { false },
        onProcessStarted: (RunProcess) -> Unit = {},
        onDone: () -> Unit = {},
    ): JobInfo {
        val id = JobInfo.buildId(ids)
        val dir = File(config.folders.jobsDir, id).apply { mkdirs() }
        File(dir, "cmd").writeText(cmd)
        File(dir, "started").writeText(System.currentTimeMillis().toString())
        File(dir, "timeout").writeText((timeoutMs / 1000).toString())
        val pidFile = File(dir, "pid")
        val exitFile = File(dir, "exit")
        val wrapper = "printf %s \"\$\$\" > '${pidFile.absolutePath}'; '${config.shell}' -c \"\$RECEPTOR_CMD\"; " +
            "printf %s \"\$?\" > '${exitFile.absolutePath}'"
        val job = JobInfo(id, dir)
        val process = spawn(wrapper, cmd, env, cwd ?: config.home, job.log)
        withRunProcess(process, pidFile, onProcessStarted) { runProcess ->
            val deadline = System.currentTimeMillis() + PID_WAIT_MS
            while (!pidFile.exists() && process.isAlive && System.currentTimeMillis() < deadline) Thread.sleep(PID_POLL_MS)
            val entered = AtomicBoolean(false)
            scope.launch(Dispatchers.IO) {
                entered.set(true)
                try {
                    if (!awaitProcess(process, timeoutMs, held)) {
                        killGroup(process, pidFile, runProcess.leaderPid)
                        exitFile.writeText(Exit.TIMEOUT.toString())
                    }
                } catch (e: CancellationException) {
                    withContext(NonCancellable) { killGroup(process, pidFile, runProcess.leaderPid) }
                    throw e
                }
            }.invokeOnCompletion { failure ->
                if (failure != null && !entered.get()) {
                    killGroupNow(process, pidFile, runProcess.leaderPid)
                }
                onDone()
            }
        }
        return job
    }

    fun deleteExpired() = ExecOutput.deleteExpired(config.folders, clock, recordFailure)

    private fun buildEnvironment(extra: Map<String, String>): Map<String, String> =
        mapOf(
            "HOME" to config.home.absolutePath,
            "TMPDIR" to config.tmp.absolutePath,
            "PATH" to config.path,
            "LANG" to "C.UTF-8",
            "TERM" to "dumb",
        ) + config.extraEnv + extra

    private fun start(cmd: String, env: Map<String, String>, cwd: File, log: File, pidFile: File): Process {
        val wrapper = "printf %s \"\$\$\" > '${pidFile.absolutePath}'; exec '${config.shell}' -c \"\$RECEPTOR_CMD\""
        return spawn(wrapper, cmd, env, cwd, log)
    }

    private fun spawn(wrapper: String, cmd: String, env: Map<String, String>, cwd: File, log: File): Process {
        config.restoreBundledBinaries()
        val argv = buildList {
            config.setsid?.let { add(it) }
            add(config.shell); add("-c"); add(wrapper)
        }
        val pb = ProcessBuilder(argv)
            .directory(cwd.takeIf { it.isDirectory } ?: config.home)
            .redirectErrorStream(true)
            .redirectOutput(ProcessBuilder.Redirect.to(log))
            .redirectInput(ProcessBuilder.Redirect.from(File(NO_INPUT)))
        val e = pb.environment()
        e.clear()
        e.putAll(buildEnvironment(env))
        e["RECEPTOR_CMD"] = cmd
        return pb.start()
    }

    private inline fun <T> withRunProcess(
        process: Process,
        pidFile: File,
        onProcessStarted: (RunProcess) -> Unit,
        run: (RunProcess) -> T,
    ): T {
        var pid: Int? = null
        try {
            pid = process.leaderPid()
            val startTime = ProcessStat.read(pid)?.startTimeTicks
            val runProcess = RunProcess(pid, startTime, isOwnSession = config.setsid != null)
            onProcessStarted(runProcess)
            return run(runProcess)
        } catch (failure: Throwable) {
            if (pid == null) process.destroyForcibly() else killGroupNow(process, pidFile, pid)
            throw failure
        }
    }

    private suspend fun killGroup(process: Process, pidFile: File, leaderPid: Int) {
        signalProcessGroup(pidFile, leaderPid)
        killProcess(process)
    }

    private fun killGroupNow(process: Process, pidFile: File, leaderPid: Int) {
        try {
            signalProcessGroup(pidFile, leaderPid)
        } finally {
            process.destroyForcibly()
        }
        process.waitFor(GROUP_KILL_WAIT_SECONDS, TimeUnit.SECONDS)
    }

    private fun signalProcessGroup(pidFile: File, leaderPid: Int) {
        if (config.setsid == null) return
        val pid = leaderPid.takeIf { it > 0 }
            ?: regularFiles.openRegular(pidFile)?.use { it.readNBytes(MAX_PID_BYTES) }?.toString(Charsets.UTF_8)?.trim()?.toIntOrNull()
        if (pid != null) {
            recordFailure.runOrLetRecorderHandleFailure("Shell process group kill failed") {
                ProcessBuilder(config.kill, "-9", "--", "-$pid").start().waitFor(GROUP_KILL_WAIT_SECONDS, TimeUnit.SECONDS)
            }
        }
    }

    private suspend fun killProcess(process: Process) {
        process.destroyForcibly()
        repeat(EXIT_POLLS) { if (!process.isAlive) return; delay(EXIT_POLL_MS) }
    }

    companion object {
        const val TICK_MS = 5_000L
        const val HOLD_POLL_MS = 1_000L
        private const val MAX_PID_BYTES = 16
        private const val PID_WAIT_MS = 2_000L
        private const val PID_POLL_MS = 5L
        private const val GROUP_KILL_WAIT_SECONDS = 2L
        private const val EXIT_POLLS = 20
        private const val EXIT_POLL_MS = 50L
        private const val NO_INPUT = "/dev/null"
    }
}
