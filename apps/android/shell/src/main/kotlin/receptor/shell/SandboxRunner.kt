package receptor.shell

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.runBlocking
import receptor.core.FailureRecorder
import receptor.core.sandbox.SandboxEgress
import receptor.core.sandbox.SandboxHold
import receptor.core.sandbox.SandboxLaunch
import receptor.core.sandbox.SandboxRunFrame
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

data class SandboxRunBinding(
    val extraVariables: Map<String, String> = emptyMap(),
    val cancelOnStreamLoss: Boolean = false,
    val onProcessStarted: (RunProcess) -> Unit = {},
    val onControlReady: (cancel: () -> Unit) -> Unit = {},
) {
    companion object {
        val NONE = SandboxRunBinding()
    }
}

class SandboxRunner(
    private val shell: Shell,
    private val appScope: CoroutineScope,
    private val egressSocketPath: String? = null,
    private val recordFailure: FailureRecorder,
) {
    private val jobs = AtomicInteger(0)
    private var scope = buildScope()
    private val openStreams = ConcurrentHashMap.newKeySet<RunStream>()

    private fun buildScope() = CoroutineScope(appScope.coroutineContext + SupervisorJob(appScope.coroutineContext[Job]))

    @Synchronized
    fun stopRuns(kill: () -> Boolean): Boolean {
        val runs = checkNotNull(scope.coroutineContext[Job])
        val hadPendingRuns = runs.children.any()
        runs.cancel()
        val isKilled = kill()
        openStreams.forEach(RunStream::close)
        if (!isDrained(runs)) {
            recordFailure("Sandbox runs did not drain")
            return false
        }
        val isStopped = if (hadPendingRuns) kill() else isKilled
        if (isStopped) scope = buildScope()
        return isStopped
    }

    private fun isDrained(runs: Job): Boolean = runBlocking { withTimeoutOrNull(STOP_DRAIN_MS) { runs.join() } } != null

    val runningJobs: Int get() = jobs.get()

    @Synchronized
    fun start(
        launch: SandboxLaunch,
        input: InputStream,
        output: OutputStream,
        close: () -> Unit,
        admitsFrame: (String) -> Boolean = { true },
        binding: SandboxRunBinding = SandboxRunBinding.NONE,
    ): Boolean {
        if (!scope.isActive) {
            close()
            return false
        }
        val stream = RunStream(close).also(openStreams::add)
        val frames = FrameWriter(output, admitsFrame)
        if (launch.background) startJob(launch, input, frames, stream::close, binding)
        else runToTheEnd(launch, input, frames, stream::close, binding)
        return true
    }

    private inner class RunStream(private val closeStream: () -> Unit) {
        fun close() {
            if (openStreams.remove(this)) closeStream()
        }
    }

    private fun runToTheEnd(
        launch: SandboxLaunch,
        input: InputStream,
        frames: FrameWriter,
        close: () -> Unit,
        binding: SandboxRunBinding,
    ) {
        val held = AtomicBoolean(false)
        val work = scope.launch(Dispatchers.IO) {
            try {
                val result = shell.run(
                    launch.cmd,
                    buildVariables(launch, binding.extraVariables),
                    launch.timeoutMs,
                    launch.cwd?.let(::File),
                    { frames.write(SandboxRunFrame.Tick(it)) },
                    { held.get() },
                    binding.onProcessStarted,
                )
                frames.write(result.toFinishedFrame())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                recordFailure("Sandbox run failed")
            }
        }
        binding.onControlReady { work.cancel() }
        work.invokeOnCompletion { close() }
        appScope.launch(Dispatchers.IO) {
            readHolds(input, held)
            if (work.isActive) work.cancel()
        }
    }

    private fun readHolds(input: InputStream, held: AtomicBoolean) {
        try {
            input.bufferedReader().forEachLine { held.set(SandboxHold.parse(it).held) }
        } catch (e: IOException) {
            recordFailure("Sandbox hold stream ended")
        } catch (e: IllegalArgumentException) {
            recordFailure("Sandbox hold frame refused")
        }
    }

    private fun startJob(
        launch: SandboxLaunch,
        input: InputStream,
        frames: FrameWriter,
        close: () -> Unit,
        binding: SandboxRunBinding,
    ) {
        val jobScope = scope
        val runJob = SupervisorJob(jobScope.coroutineContext[Job])
        val runScope = CoroutineScope(jobScope.coroutineContext + runJob)
        val held = AtomicBoolean(false)
        try {
            binding.onControlReady { runJob.cancel() }
        } catch (failure: Throwable) {
            runJob.cancel()
            close()
            throw failure
        }
        val holds = appScope.launch(Dispatchers.IO) {
            try {
                readHolds(input, held)
            } finally {
                held.set(false)
                if (binding.cancelOnStreamLoss) runJob.cancel()
            }
        }
        val start = runScope.launch(Dispatchers.IO) {
            val reported = CompletableDeferred<Unit>()
            val counted = AtomicBoolean(true)
            fun releaseJob() {
                if (counted.getAndSet(false)) {
                    jobs.decrementAndGet()
                    holds.cancel()
                }
            }
            jobs.incrementAndGet()
            try {
                val job = shell.startJob(
                    launch.cmd,
                    buildVariables(launch, binding.extraVariables),
                    launch.timeoutMs,
                    launch.cwd?.let(::File),
                    runScope,
                    held = { held.get() },
                    onProcessStarted = binding.onProcessStarted,
                ) {
                    releaseJob()
                    appScope.launch {
                        reported.await()
                        frames.write(SandboxRunFrame.JobEnded)
                    }.invokeOnCompletion {
                        runJob.cancel()
                        close()
                    }
                }
                frames.write(SandboxRunFrame.JobStarted(job.id, job.log.absolutePath))
                reported.complete(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                recordFailure("Sandbox job start failed")
            } finally {
                if (!reported.isCompleted) {
                    releaseJob()
                    reported.cancel()
                    runJob.cancel()
                    close()
                }
            }
        }
        start.invokeOnCompletion {
            if (it != null) {
                holds.cancel()
                runJob.cancel()
                close()
            }
        }
    }

    private fun buildVariables(launch: SandboxLaunch, extra: Map<String, String>): Map<String, String> {
        val base = launch.variables + extra
        if (!launch.usesEgressProxy || egressSocketPath == null) return base
        return base + (SandboxEgress.ALL_PROXY_VAR to SandboxEgress.buildAllProxyValue(egressSocketPath))
    }

    private companion object {
        const val STOP_DRAIN_MS = 2_000L
    }

    private inner class FrameWriter(output: OutputStream, private val admitsFrame: (String) -> Boolean) {
        private val writer = output.bufferedWriter()
        private var isBroken = false

        @Synchronized
        fun write(frame: SandboxRunFrame) {
            if (isBroken) return
            val encoded = SandboxRunFrame.encode(frame)
            if (!admitsFrame(encoded)) {
                isBroken = true
                recordFailure("Sandbox frame over the size cap")
                return
            }
            try {
                writer.write(encoded)
                writer.write("\n")
                writer.flush()
            } catch (e: IOException) {
                isBroken = true
                recordFailure("Sandbox frame write failed")
            }
        }
    }
}

fun ExecResult.toFinishedFrame() = SandboxRunFrame.Finished(exitCode, output, truncated, outputPath, durationMs, timedOut)
