package receptor.shell

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import receptor.core.sandbox.SandboxHold
import receptor.core.sandbox.CodeRunRequest
import receptor.core.sandbox.SandboxRunFrame
import receptor.core.sandbox.SandboxTrigger
import receptor.core.testIds
import java.io.File
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SandboxRunnerTest {
    private val root: File = Files.createTempDirectory("receptor-sandbox-run").toFile()
    private val home = File(root, "home").apply { mkdirs() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val failures = mutableListOf<String>()
    private val shell = Shell(ShellConfig("/bin/sh", home, File(root, "tmp"), "/usr/bin:/bin"), testIds()) { failures += it }
    private val runner = SandboxRunner(shell, scope) { synchronized(failures) { failures += it } }

    @AfterTest fun cleanUp() {
        scope.cancel()
        root.deleteRecursively()
    }

    private class Stream {
        val toRunner = PipedOutputStream()
        val runnerInput = PipedInputStream(toRunner)
        val fromRunner = PipedInputStream(1 shl 16)
        val runnerOutput = PipedOutputStream(fromRunner)
        val closed = CountDownLatch(1)

        fun close() {
            runnerOutput.close()
            closed.countDown()
        }

        fun readFrames(): List<SandboxRunFrame> = fromRunner.bufferedReader().readLines().map(SandboxRunFrame::parse)
    }

    private fun start(run: CodeRunRequest): Stream = Stream().also { s -> runner.start(run.toLaunch(), s.runnerInput, s.runnerOutput, s::close) }

    @Test fun aRunEndsWithItsResultAndItsTriggersVariables() {
        val stream = start(CodeRunRequest("echo \"\$RECEPTOR_TRIGGER \$RECEPTOR_EVENT\"; exit 3", timeoutMs = 10_000, trigger = SandboxTrigger("morning", "{}")))
        val frames = stream.readFrames()
        val result = frames.last() as SandboxRunFrame.Finished
        assertEquals(3, result.exitCode)
        assertEquals("morning {}\n", result.output)
        assertEquals(false, result.timedOut)
        assertTrue(frames.dropLast(1).all { it is SandboxRunFrame.Tick })
    }

    @Test fun aRunPastItsTimeLimitIsStoppedAndSaysSo() {
        val stream = start(CodeRunRequest("sleep 30", timeoutMs = 300))
        val result = stream.readFrames().last() as SandboxRunFrame.Finished
        assertTrue(result.timedOut)
    }

    @Test fun closingTheFrontsEndStopsTheRun() {
        val marker = File(home, "survived")
        val stream = start(CodeRunRequest("sleep 3; touch '${marker.absolutePath}'", timeoutMs = 60_000))
        stream.toRunner.write((SandboxHold(held = true).toJson() + "\n").toByteArray())
        stream.toRunner.close()
        assertTrue(stream.closed.await(10, TimeUnit.SECONDS))
        Thread.sleep(3_500)
        assertEquals(false, marker.exists())
    }

    @Test fun aBackgroundJobReportsItsIdAtOnceAndItsEndLater() {
        val stream = start(CodeRunRequest("echo done", timeoutMs = 10_000, background = true))
        val frames = stream.readFrames()
        val started = frames.first() as SandboxRunFrame.JobStarted
        assertTrue(started.jobId.startsWith("j"))
        assertTrue(started.logPath.endsWith("/${started.jobId}/log"))
        assertEquals(SandboxRunFrame.JobEnded, frames.last())
        assertEquals(2, frames.size)
        assertEquals(0, runner.runningJobs)
    }

    @Test fun `a background job stays alive during a hold and resumes its timeout afterwards`() {
        val stream = Stream()
        stream.toRunner.write((SandboxHold(held = true).toJson() + "\n").toByteArray())
        try {
            runner.start(
                CodeRunRequest("sleep 30", timeoutMs = 400, background = true).toLaunch(),
                stream.runnerInput,
                stream.runnerOutput,
                stream::close,
            )
            val frames = stream.fromRunner.bufferedReader()
            val started = SandboxRunFrame.parse(frames.readLine()) as SandboxRunFrame.JobStarted
            assertFalse(stream.closed.await(800, TimeUnit.MILLISECONDS))
            stream.toRunner.write((SandboxHold(held = false).toJson() + "\n").toByteArray())
            assertTrue(stream.closed.await(5, TimeUnit.SECONDS))
            assertEquals(SandboxRunFrame.JobEnded, SandboxRunFrame.parse(frames.readLine()))
            assertEquals("124", File(started.logPath).resolveSibling("exit").readText())
        } finally {
            stream.toRunner.close()
        }
    }

    @Test fun stopSignalsKillBeforeWaitingForAFrameWriter() {
        val writing = CountDownLatch(1)
        val released = CountDownLatch(1)
        val source = Stream()
        val writer = object : java.io.OutputStream() {
            override fun write(value: Int) {
                writing.countDown()
                released.await(5, TimeUnit.SECONDS)
            }

            override fun write(bytes: ByteArray, offset: Int, length: Int) = write(0)
        }
        runner.start(CodeRunRequest("echo done", timeoutMs = 10_000).toLaunch(), source.runnerInput, writer, source::close)
        try {
            assertTrue(writing.await(5, TimeUnit.SECONDS))
            var signalledBeforeClose = false
            assertTrue(runner.stopRuns {
                if (released.count == 1L) signalledBeforeClose = source.closed.count == 1L
                released.countDown()
                true
            })
            assertTrue(signalledBeforeClose)
        } finally {
            released.countDown()
            source.toRunner.close()
        }
    }

    @Test fun stopRunsKillsABackgroundJobAndRecoversForLaterRuns() {
        val started = start(CodeRunRequest("sleep 30", timeoutMs = 30_000, background = true))
        val firstFrame = started.fromRunner.bufferedReader().readLine()
        assertTrue(SandboxRunFrame.parse(firstFrame) is SandboxRunFrame.JobStarted)
        val killed = AtomicBoolean(false)
        assertTrue(runner.stopRuns { killed.set(true); true })
        assertTrue(killed.get())
        val after = start(CodeRunRequest("echo ok", timeoutMs = 5_000)).readFrames().last() as SandboxRunFrame.Finished
        assertEquals("ok\n", after.output)
    }

    @Test fun usesEgressProxySetsAllProxyOnlyWhenRequested() {
        val sockPath = File(root, "tmp/.receptor/net.sock").absolutePath
        val proxiedRunner = SandboxRunner(shell, scope, egressSocketPath = sockPath) { synchronized(failures) { failures += it } }
        fun runWith(usesProxy: Boolean): String {
            val s = Stream()
            proxiedRunner.start(
                CodeRunRequest("printf '%s' \"\$ALL_PROXY\"", timeoutMs = 10_000, usesEgressProxy = usesProxy).toLaunch(),
                s.runnerInput,
                s.runnerOutput,
                s::close,
            )
            return (s.readFrames().last() as SandboxRunFrame.Finished).output
        }
        assertEquals("socks5h://localhost$sockPath", runWith(usesProxy = true))
        assertEquals("", runWith(usesProxy = false))
    }

    @Test fun aFrameOverTheCapIsDroppedAndTheStreamStillCloses() {
        val stream = Stream()
        runner.start(
            CodeRunRequest("printf 'x%.0s' \$(seq 1 500)", timeoutMs = 10_000).toLaunch(),
            stream.runnerInput,
            stream.runnerOutput,
            stream::close,
            admitsFrame = { it.length < 200 },
        )
        assertTrue(stream.closed.await(5, TimeUnit.SECONDS))
        assertTrue(stream.readFrames().none { it is SandboxRunFrame.Finished })
        assertTrue(failures.contains("Sandbox frame over the size cap"))
    }

    @Test fun aFailedStartReleasesTheJobAndAllowsAnotherRun() {
        val stream = Stream()
        val run = CodeRunRequest("true", timeoutMs = 5_000, background = true)
        val binding = SandboxRunBinding(onProcessStarted = { error("Start failed") })
        stream.toRunner.close()
        runner.start(run.toLaunch(), stream.runnerInput, stream.runnerOutput, stream::close, binding = binding)
        assertTrue(stream.closed.await(5, TimeUnit.SECONDS))
        assertEquals(0, runner.runningJobs)
        assertEquals(listOf("Sandbox job start failed"), failures)
        assertEquals(SandboxRunFrame.JobEnded, start(run).readFrames().last())
        assertEquals(0, runner.runningJobs)
    }

    @Test fun aFailedControlRegistrationClosesTheBackgroundStream() {
        val stream = Stream()
        val run = CodeRunRequest("true", timeoutMs = 5_000, background = true)
        val binding = SandboxRunBinding(onControlReady = { error("Registration failed") })
        assertFailsWith<IllegalStateException> {
            runner.start(run.toLaunch(), stream.runnerInput, stream.runnerOutput, stream::close, binding = binding)
        }
        assertEquals(0L, stream.closed.count)
        assertEquals(0, runner.runningJobs)
        assertTrue(runner.stopRuns { true })
    }
}
