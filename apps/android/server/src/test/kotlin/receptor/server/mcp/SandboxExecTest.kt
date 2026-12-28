package receptor.server.mcp

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import receptor.core.Exit
import receptor.core.mcp.CallEnvironment
import receptor.core.sandbox.SandboxRun
import receptor.core.sandbox.SandboxRunFrame
import receptor.core.sandbox.SandboxSlot
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SandboxExecTest {
    private val slot = SandboxSlot.OFFLINE1
    private val run = SandboxRun("true", timeoutMs = 1, call = CallEnvironment("grant", "Client", "call"))
    private val job = run.copy(background = true)
    private val failures = mutableListOf<String>()
    private val finished = SandboxRunFrame.Finished(Exit.OK, "done", false, durationMs = 0, timedOut = false)

    @Test fun aForegroundRunTimesOutWhenNoResultArrives() = runBlocking {
        val closed = CountDownLatch(1)
        val result = buildExec(silentUntil(closed), closed::countDown).runToTheEnd(slot, run, {}, { false })
        assertEquals(Exit.TIMEOUT, result.exitCode)
        assertEquals(true, result.timedOut)
        assertEquals(0L, closed.count)
        assertEquals("Sandbox run timed out", failures.first())
    }

    @Test fun theForegroundDeadlineWaitsWhileTheOwnerIsAsked() = runBlocking {
        val frames = object : InputStream() {
            private val bytes = toLine(finished).byteInputStream()

            override fun read(): Int {
                Thread.sleep(PAST_THE_DEADLINE_MS)
                return bytes.read()
            }
        }
        val result = buildExec(frames) {}.runToTheEnd(slot, run, {}, { true })
        assertEquals("done", result.output)
        assertEquals(emptyList(), failures)
    }

    @Test fun aSlowHoldCheckStillCountsTowardsTheDeadline() = runBlocking {
        val closed = CountDownLatch(1)
        val slowCheckRun = run.copy(timeoutMs = SLOW_CHECK_LIMIT_MS - ANSWER_MARGIN_MS)
        val started = System.nanoTime()
        val result = buildExec(silentUntil(closed), closed::countDown).runToTheEnd(slot, slowCheckRun, {}, {
            delay(SLOW_HOLD_CHECK_MS)
            false
        })
        val tookMs = (System.nanoTime() - started) / 1_000_000
        assertEquals(Exit.TIMEOUT, result.exitCode)
        assertTrue(tookMs < SLOW_CHECK_LIMIT_MS + 2 * SLOW_HOLD_CHECK_MS, "took $tookMs ms")
    }

    @Test fun aBackgroundStartClosesTheStreamWhenNoJobFrameArrives() = runBlocking {
        val closed = CountDownLatch(1)
        assertEquals(SandboxExec.UNREACHABLE, notStarted(buildExec(silentUntil(closed), closed::countDown).startJob(slot, job, this) { error("No job started") }))
        assertEquals(0L, closed.count)
        assertEquals("Sandbox job did not start", failures.last())
    }

    @Test fun aRunFrameOverTheLineLimitIsDeclined() = runBlocking {
        val line = SandboxRunFrame.encode(finished) + " ".repeat(128 * 1024) + "\n"
        val result = buildExec(line.byteInputStream()) {}.runToTheEnd(slot, run, {}, { false })
        assertEquals(Exit.UNAVAILABLE, result.exitCode)
        assertEquals(listOf("Sandbox run frame unreadable"), failures)
    }

    @Test fun aJobFrameIsAcceptedOnlyWithAJobIdAndItsOwnLogPath() = runBlocking {
        val id = "jabcdef"
        val log = "/data/home/.receptor/jobs/$id/log"
        val started = started(buildExec(toLine(SandboxRunFrame.JobStarted(id, log)).byteInputStream()) {}.startJob(slot, job, this) {})
        assertEquals(id to log, started.id to started.logPath)
        val forged = listOf(
            SandboxRunFrame.JobStarted("unfinished", "/data/home/.receptor/jobs/unfinished/log"),
            SandboxRunFrame.JobStarted(id, "/data/home/log"),
            SandboxRunFrame.JobStarted(id, "/data/home/../.receptor/jobs/$id/log"),
            SandboxRunFrame.JobStarted(id, "/data/home\n/.receptor/jobs/$id/log"),
        )
        for (frame in forged) assertEquals(SandboxExec.UNREACHABLE, notStarted(buildExec(toLine(frame).byteInputStream()) {}.startJob(slot, job, this) {}), frame.toString())
    }

    @Test fun aBackgroundJobForwardsHoldFramesWhileRunning() = runBlocking {
        val id = "jabcdef"
        val log = "/data/home/.receptor/jobs/$id/log"
        val frameOut = java.io.PipedOutputStream()
        val frameIn = java.io.PipedInputStream(frameOut)
        val holdIn = java.io.PipedInputStream()
        val holdOut = java.io.PipedOutputStream(holdIn)
        val ended = CountDownLatch(1)
        val exec = SandboxExec(object : Sandboxes by Sandboxes.None {
            override suspend fun startRun(slot: SandboxSlot, run: SandboxRun) =
                SandboxStream(frameIn, holdOut) {
                    runCatching { frameIn.close() }
                    runCatching { holdOut.close() }
                }
        }, ANSWER_MARGIN_MS, failures::add)
        frameOut.write(toLine(SandboxRunFrame.JobStarted(id, log)).toByteArray())
        frameOut.flush()
        val isHeld = java.util.concurrent.atomic.AtomicBoolean(true)
        val started = exec.startJob(slot, job, this, held = { isHeld.get() }) { ended.countDown() }
        assertEquals(id, started(started).id)
        val holds = holdIn.bufferedReader()
        assertEquals(receptor.core.sandbox.SandboxHold(held = true), receptor.core.sandbox.SandboxHold.parse(holds.readLine()))
        isHeld.set(false)
        assertEquals(receptor.core.sandbox.SandboxHold(held = false), receptor.core.sandbox.SandboxHold.parse(holds.readLine()))
        frameOut.write(toLine(SandboxRunFrame.JobEnded).toByteArray())
        frameOut.flush()
        frameOut.close()
        assertTrue(ended.await(5, TimeUnit.SECONDS))
    }

    @Test fun oneAgentsRunsAreLimitedAndLeaveOtherAgentsAlone() = runBlocking {
        val ends = List(SandboxRunPlaces.MAX_RUNS_PER_SLOT + 1) { CountDownLatch(1) }
        val opened = java.util.concurrent.atomic.AtomicInteger(0)
        val exec = SandboxExec(object : Sandboxes by Sandboxes.None {
            override val runPlaces = SandboxRunPlaces()

            override suspend fun startRun(slot: SandboxSlot, run: SandboxRun): SandboxStream {
                val end = ends[opened.getAndIncrement() % ends.size]
                val start = toLine(SandboxRunFrame.JobStarted("jabcdef", "/data/home/.receptor/jobs/jabcdef/log")).byteInputStream()
                return SandboxStream(java.io.SequenceInputStream(start, silentUntil(end)), ByteArrayOutputStream(), end::countDown)
            }
        }, ANSWER_MARGIN_MS, failures::add)
        val ended = CountDownLatch(1)
        val waitingJob = job.copy(timeoutMs = 5_000)
        repeat(SandboxRunPlaces.MAX_RUNS_PER_SLOT) { started(exec.startJob(slot, waitingJob, this) { ended.countDown() }) }

        assertEquals(Exit.RETRY_LATER, exec.runToTheEnd(slot, run, {}, { false }).exitCode)
        assertEquals(SandboxExec.BUSY, notStarted(exec.startJob(slot, waitingJob, this) {}))
        started(exec.startJob(SandboxSlot.OFFLINE2, waitingJob, this) {})

        ends.first().countDown()
        assertTrue(ended.await(5, TimeUnit.SECONDS))
        started(exec.startJob(slot, waitingJob, this) {})
        ends.forEach { it.countDown() }
    }

    @Test fun aFullSandboxCanStillListAndStopItsJobs() = runBlocking {
        val end = CountDownLatch(1)
        val exec = SandboxExec(object : Sandboxes by Sandboxes.None {
            override val runPlaces = SandboxRunPlaces()

            override suspend fun startRun(slot: SandboxSlot, run: SandboxRun): SandboxStream {
                if (!run.background) return SandboxStream(toLine(finished).byteInputStream(), ByteArrayOutputStream()) {}
                val start = toLine(SandboxRunFrame.JobStarted("jabcdef", "/data/home/.receptor/jobs/jabcdef/log")).byteInputStream()
                return SandboxStream(java.io.SequenceInputStream(start, silentUntil(end)), ByteArrayOutputStream(), end::countDown)
            }
        }, ANSWER_MARGIN_MS, failures::add)
        repeat(SandboxRunPlaces.MAX_RUNS_PER_SLOT) { started(exec.startJob(slot, job.copy(timeoutMs = 5_000), this) {}) }

        val exitCodes = listOf("receptor job list", "receptor job kill jabcdef", "receptor job kill jabcdef; sleep 60").map {
            exec.runToTheEnd(slot, run.copy(cmd = it, timeoutMs = 5_000), {}, { false }).exitCode
        }
        end.countDown()
        assertEquals(listOf(Exit.OK, Exit.OK, Exit.RETRY_LATER), exitCodes)
    }

    private fun started(start: SandboxJobStart) = start as SandboxJobStart.Started

    private fun notStarted(start: SandboxJobStart) = (start as SandboxJobStart.NotStarted).result

    private fun toLine(frame: SandboxRunFrame) = SandboxRunFrame.encode(frame) + "\n"

    private fun silentUntil(closed: CountDownLatch) = object : InputStream() {
        override fun read(): Int {
            closed.await(SILENCE_LIMIT_S, TimeUnit.SECONDS)
            return -1
        }
    }

    private fun buildExec(frames: InputStream, close: () -> Unit): SandboxExec =
        SandboxExec(object : Sandboxes by Sandboxes.None {
            override suspend fun startRun(slot: SandboxSlot, run: SandboxRun) =
                SandboxStream(frames, ByteArrayOutputStream(), close)
        }, ANSWER_MARGIN_MS, failures::add)

    private companion object {
        const val ANSWER_MARGIN_MS = 50L
        const val PAST_THE_DEADLINE_MS = 300L
        const val SILENCE_LIMIT_S = 10L
        const val SLOW_CHECK_LIMIT_MS = 2_500L
        const val SLOW_HOLD_CHECK_MS = 1_000L
    }
}
