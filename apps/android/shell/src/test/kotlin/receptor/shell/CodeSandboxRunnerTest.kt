package receptor.shell

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import receptor.core.sandbox.CodeRunRequest
import receptor.core.sandbox.SandboxHold
import receptor.core.sandbox.SandboxRunFrame
import receptor.core.testIds
import receptor.core.wire.Wire
import java.io.File
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CodeSandboxRunnerTest {
    private val root: File = Files.createTempDirectory("receptor-code-runner").toFile()
    private val home = File(root, "home").apply { mkdirs() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val failures = mutableListOf<String>()
    private val shell = Shell(
        ShellConfig(
            shell = "/bin/sh",
            home = home,
            tmp = File(root, "tmp"),
            path = "/usr/bin:/bin",
        ),
        testIds(),
    ) { synchronized(failures) { failures += it } }
    private val runner = SandboxRunner(shell, scope) { synchronized(failures) { failures += it } }

    @AfterTest fun tearDown() {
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

    @Test fun aRunGetsItsOwnReceptorSocketAndNoCallGrant() {
        val seenProcess = AtomicReference<RunProcess>()
        val stream = Stream()
        val launch = CodeRunRequest(
            cmd = """printf '%s|%s' "${'$'}RECEPTOR_SOCKET" "${'$'}RECEPTOR_GRANT" """,
            timeoutMs = 10_000L,
        ).toLaunch()
        runner.start(
            launch,
            stream.runnerInput,
            stream.runnerOutput,
            stream::close,
            binding = SandboxRunBinding(
                extraVariables = mapOf(Wire.SOCKET_VARIABLE to "@slot.run.abc"),
                cancelOnStreamLoss = true,
                onProcessStarted = seenProcess::set,
            ),
        )
        val finished = stream.readFrames().last() as SandboxRunFrame.Finished
        assertEquals(0, finished.exitCode)
        assertEquals("@slot.run.abc|", finished.output)
        val process = seenProcess.get()
        assertNotNull(process)
        assertTrue(process.leaderPid > 0)
        assertTrue(process.isOwnSession)
    }

    @Test fun hostDeathCancelsForegroundAndBackgroundRunsWithoutStoppingSiblingRuns() {
        val fgMarker = File(home, "fg-survived")
        val bgMarker = File(home, "bg-survived")
        val fgCancel = AtomicReference<() -> Unit>()
        val bgCancel = AtomicReference<() -> Unit>()
        val fgReady = CountDownLatch(1)
        val bgReady = CountDownLatch(1)

        val fgStream = Stream()
        runner.start(
            CodeRunRequest("sleep 3; touch '${fgMarker.absolutePath}'", timeoutMs = 30_000L).toLaunch(),
            fgStream.runnerInput,
            fgStream.runnerOutput,
            fgStream::close,
            binding = SandboxRunBinding(
                cancelOnStreamLoss = true,
                onProcessStarted = { fgReady.countDown() },
                onControlReady = fgCancel::set,
            ),
        )

        val bgStream = Stream()
        runner.start(
            CodeRunRequest("sleep 3; touch '${bgMarker.absolutePath}'", timeoutMs = 30_000L, background = true).toLaunch(),
            bgStream.runnerInput,
            bgStream.runnerOutput,
            bgStream::close,
            binding = SandboxRunBinding(
                cancelOnStreamLoss = true,
                onProcessStarted = { bgReady.countDown() },
                onControlReady = bgCancel::set,
            ),
        )

        val siblingStream = Stream()
        runner.start(
            CodeRunRequest("sleep 0.5; echo alive", timeoutMs = 10_000L).toLaunch(),
            siblingStream.runnerInput,
            siblingStream.runnerOutput,
            siblingStream::close,
            binding = SandboxRunBinding(cancelOnStreamLoss = true),
        )

        assertTrue(fgReady.await(5, TimeUnit.SECONDS))
        assertTrue(bgReady.await(5, TimeUnit.SECONDS))
        fgCancel.get().invoke()
        bgCancel.get().invoke()

        assertTrue(fgStream.closed.await(5, TimeUnit.SECONDS))
        assertTrue(bgStream.closed.await(5, TimeUnit.SECONDS))
        val siblingResult = siblingStream.readFrames().last() as SandboxRunFrame.Finished
        assertEquals("alive\n", siblingResult.output)
        Thread.sleep(3_200L)
        assertFalse(fgMarker.exists())
        assertFalse(bgMarker.exists())
        assertEquals(0, runner.runningJobs)
    }

    @Test fun closingRunStreamCancelsCodeBackgroundJob() {
        val marker = File(home, "bg-stream-loss")
        val started = CountDownLatch(1)
        val stream = Stream()
        runner.start(
            CodeRunRequest("sleep 3; touch '${marker.absolutePath}'", timeoutMs = 30_000L, background = true).toLaunch(),
            stream.runnerInput,
            stream.runnerOutput,
            stream::close,
            binding = SandboxRunBinding(
                cancelOnStreamLoss = true,
                onProcessStarted = { started.countDown() },
            ),
        )
        assertTrue(started.await(5, TimeUnit.SECONDS))
        stream.toRunner.write((SandboxHold(held = true).toJson() + "\n").toByteArray())
        stream.toRunner.close()
        assertTrue(stream.closed.await(5, TimeUnit.SECONDS))
        Thread.sleep(3_200L)
        assertFalse(marker.exists())
        assertEquals(0, runner.runningJobs)
    }
}
