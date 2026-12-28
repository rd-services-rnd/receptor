package receptor.server.mcp

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import receptor.core.Clock
import receptor.core.Exit
import receptor.core.testIds
import receptor.shell.ExecOutput
import receptor.shell.ExecResult
import receptor.shell.ExecWait
import java.io.File
import java.util.concurrent.TimeUnit

class ReceptorProcessRunner(private val receptor: File = File("/nonexistent/receptor")) : ReceptorRunner {
    private val clock = Clock(System::currentTimeMillis)
    private val ids = testIds()

    override suspend fun run(
        run: ReceptorRun,
        onTick: suspend (elapsedMs: Long) -> Unit,
        held: suspend () -> Boolean,
    ): ExecResult = withContext(Dispatchers.IO) {
        val log = ExecOutput.logFile(run.folders, ExecOutput.createRunId(run.folders, clock, ids))
        val startedAtMs = clock.now()
        val process = ProcessBuilder(listOf(receptor.absolutePath) + run.argv)
            .directory(run.folders.home)
            .redirectErrorStream(true)
            .redirectOutput(log)
            .start()
        process.outputStream.use { it.write(run.stdin.orEmpty().toByteArray()) }
        val finished = ExecWait.await(run.timeoutMs, held, onTick, recordFailure = {}) { sliceMs ->
            runInterruptible { process.waitFor(sliceMs, TimeUnit.MILLISECONDS) }
        }
        if (!finished) process.destroyForcibly()
        val exitCode = if (finished) process.exitValue() else Exit.TIMEOUT
        ExecOutput.finish(exitCode, log, clock.now() - startedAtMs, timedOut = !finished, recordFailure = {})
    }
}
