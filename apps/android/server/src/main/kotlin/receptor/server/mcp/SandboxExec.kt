package receptor.server.mcp

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException
import receptor.core.Clip
import receptor.core.Exit
import receptor.core.catchAndRecordFailureRethrowingCancellation
import receptor.core.cli.Reason
import receptor.core.cli.ShellAnswered
import receptor.core.sandbox.SandboxHold
import receptor.core.sandbox.SandboxRun
import receptor.core.sandbox.SandboxRunFrame
import receptor.core.sandbox.SandboxSlot
import receptor.shell.ExecResult
import receptor.shell.JobInfo
import receptor.shell.Shell
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.IOException
import kotlin.time.TimeSource

sealed interface SandboxJobStart {
    class Started(val id: String, val logPath: String) : SandboxJobStart
    class NotStarted(val result: ExecResult) : SandboxJobStart
}

class SandboxExec(
    private val sandboxes: Sandboxes,
    private val answerMarginMs: Long = ANSWER_MARGIN_MS,
    private val recordFailure: (String) -> Unit,
) {
    private val places = sandboxes.runPlaces

    suspend fun runToTheEnd(
        slot: SandboxSlot,
        run: SandboxRun,
        onTick: suspend (elapsedMs: Long) -> Unit,
        held: suspend () -> Boolean,
    ): ExecResult {
        val place = if (ShellAnswered.isOnlyJobListOrKill(run.cmd)) places.takeForJobControlOrNull(slot) else places.takeOrNull(slot)
        if (place == null) return BUSY
        return place.use { runInPlace(it, slot, run, onTick, held) }
    }

    private suspend fun runInPlace(
        place: SandboxRunPlaces.Place,
        slot: SandboxSlot,
        run: SandboxRun,
        onTick: suspend (elapsedMs: Long) -> Unit,
        held: suspend () -> Boolean,
    ): ExecResult {
        val stream = sandboxes.startRun(slot, run) ?: return UNREACHABLE
        return stream.use {
            coroutineScope {
                launch(start = CoroutineStart.UNDISPATCHED) { closeWhenCancelled(stream) }
                val result = async { readToTheResult(place, stream.frames.bufferedReader(), onTick) }
                val deadline = async(Dispatchers.IO) { sendHoldsUntilTheDeadline(stream, run.timeoutMs + answerMarginMs, held) }
                try {
                    select {
                        result.onAwait { it }
                        deadline.onAwait {
                            recordFailure("Sandbox run timed out")
                            buildTimedOut(run.timeoutMs)
                        }
                    }
                } finally {
                    coroutineContext.cancelChildren()
                }
            }
        }
    }

    suspend fun startJob(
        slot: SandboxSlot,
        run: SandboxRun,
        scope: CoroutineScope,
        held: suspend () -> Boolean = { false },
        onEnded: () -> Unit,
    ): SandboxJobStart {
        val place = places.takeOrNull(slot) ?: return SandboxJobStart.NotStarted(BUSY)
        var isRunning = false
        try {
            val started = startJobInPlace(place, slot, run, scope, held, onEnded)
            isRunning = started != null
            return started ?: SandboxJobStart.NotStarted(UNREACHABLE)
        } finally {
            if (!isRunning) place.close()
        }
    }

    private suspend fun startJobInPlace(
        place: SandboxRunPlaces.Place,
        slot: SandboxSlot,
        run: SandboxRun,
        scope: CoroutineScope,
        held: suspend () -> Boolean,
        onEnded: () -> Unit,
    ): SandboxJobStart.Started? {
        val stream = sandboxes.startRun(slot, run) ?: return null
        val frames = stream.frames.bufferedReader()
        val started = try {
            withContext(place.frameReader) {
                withTimeoutOrNull(run.timeoutMs + answerMarginMs) { readJobStart(stream, frames) }
            }
        } catch (e: Throwable) {
            stream.close()
            throw e
        }?.takeIf { JobInfo.isId(it.jobId) && JobInfo.isLogPath(it.logPath, it.jobId) }
        if (started == null) {
            stream.close()
            recordFailure("Sandbox job did not start")
            return null
        }
        scope.launch(place.frameReader) {
            val holds = launch(Dispatchers.IO) { sendHoldsUntilEnded(stream, held) }
            try {
                var frame = readFrameOrNull(frames)
                while (frame != null && frame != SandboxRunFrame.JobEnded) frame = readFrameOrNull(frames)
            } finally {
                holds.cancel()
            }
        }.invokeOnCompletion {
            stream.close()
            place.close()
            onEnded()
        }
        return SandboxJobStart.Started(started.jobId, started.logPath)
    }

    private suspend fun readJobStart(stream: SandboxStream, frames: BufferedReader): SandboxRunFrame.JobStarted? = coroutineScope {
        val closeOnCancel = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                if (!this@coroutineScope.isActive) stream.close()
            }
        }
        try {
            readFrameOrNull(frames) as? SandboxRunFrame.JobStarted
        } finally {
            closeOnCancel.cancel()
        }
    }

    private suspend fun readToTheResult(place: SandboxRunPlaces.Place, frames: BufferedReader, onTick: suspend (Long) -> Unit): ExecResult {
        while (true) {
            when (val frame = withContext(place.frameReader) { readFrameOrNull(frames) }) {
                null -> return STOPPED
                is SandboxRunFrame.Tick -> onTick(frame.elapsedMs)
                is SandboxRunFrame.Finished -> return ExecResult(frame.exitCode, frame.output, frame.truncated, frame.outputPath, frame.durationMs, frame.timedOut)
                is SandboxRunFrame.JobStarted, SandboxRunFrame.JobEnded -> recordFailure("Sandbox sent a job frame for a foreground run")
            }
        }
    }

    private fun readFrameOrNull(frames: BufferedReader): SandboxRunFrame? = try {
        readLineOrNull(frames)?.let(SandboxRunFrame::parse)
    } catch (e: IOException) {
        recordFailure("Sandbox run stream ended")
        null
    } catch (e: SerializationException) {
        recordFailure("Sandbox run frame unreadable")
        null
    } catch (e: IllegalArgumentException) {
        recordFailure("Sandbox run frame unreadable")
        null
    }

    private fun readLineOrNull(frames: BufferedReader): String? {
        val line = StringBuilder()
        while (true) {
            val char = frames.read()
            if (char == END_OF_STREAM) return line.takeIf { it.isNotEmpty() }?.toString()
            if (char == '\n'.code) return line.toString()
            require(line.length < MAX_FRAME_CHARS) { "a sandbox run frame is too long" }
            line.append(char.toChar())
        }
    }

    private suspend fun sendHoldsUntilTheDeadline(stream: SandboxStream, limitMs: Long, held: suspend () -> Boolean) {
        val holds = HoldWriter(stream.holds.bufferedWriter(), recordFailure)
        var isHeld = false
        var countedMs = 0L
        var sliceStart = TimeSource.Monotonic.markNow()
        while (countedMs < limitMs) {
            isHeld = recordFailure.catchAndRecordFailureRethrowingCancellation("Sandbox hold check failed") { held() }.getOrDefault(isHeld)
            holds.send(isHeld)
            delay(minOf(Shell.HOLD_POLL_MS, limitMs - countedMs))
            val spentMs = sliceStart.elapsedNow().inWholeMilliseconds
            sliceStart = TimeSource.Monotonic.markNow()
            if (!isHeld) countedMs += spentMs
        }
    }

    private suspend fun sendHoldsUntilEnded(stream: SandboxStream, held: suspend () -> Boolean) {
        val holds = HoldWriter(stream.holds.bufferedWriter(), recordFailure)
        var isHeld = false
        while (currentCoroutineContext().isActive) {
            isHeld = recordFailure.catchAndRecordFailureRethrowingCancellation("Sandbox hold check failed") { held() }.getOrDefault(isHeld)
            holds.send(isHeld)
            delay(Shell.HOLD_POLL_MS)
        }
    }

    private suspend fun closeWhenCancelled(stream: SandboxStream) {
        try {
            awaitCancellation()
        } finally {
            stream.close()
        }
    }

    private class HoldWriter(private val writer: BufferedWriter, private val recordFailure: (String) -> Unit) {
        private var sent = false
        private var isBroken = false

        fun send(isHeld: Boolean) {
            if (isBroken || isHeld == sent) return
            try {
                writer.write(SandboxHold(isHeld).toJson())
                writer.write("\n")
                writer.flush()
                sent = isHeld
            } catch (e: IOException) {
                isBroken = true
                recordFailure("Sandbox hold write failed")
            }
        }
    }

    companion object {
        private const val ANSWER_MARGIN_MS = 5_000L
        private const val END_OF_STREAM = -1
        private const val LONGEST_JSON_ESCAPE_CHARS = 6
        private const val OTHER_FRAME_FIELDS_CHARS = 8 * 1024
        private const val MAX_FRAME_CHARS = LONGEST_JSON_ESCAPE_CHARS * Clip.DEFAULT_LIMIT + OTHER_FRAME_FIELDS_CHARS

        private fun buildTimedOut(timeoutMs: Long) = ExecResult(
            Exit.TIMEOUT,
            "This agent's sandbox didn't answer in time.\n",
            truncated = false, outputPath = null, durationMs = timeoutMs, timedOut = true,
        )

        val UNREACHABLE = ExecResult(
            Exit.UNAVAILABLE,
            "receptor: ${Reason.UNAVAILABLE.key}: this agent's sandbox didn't answer.\nhint: Try again in a few seconds.\n",
            truncated = false, outputPath = null, durationMs = 0, timedOut = false,
        )
        val BUSY = ExecResult(
            Reason.BUSY.exit,
            "receptor: ${Reason.BUSY.key}: this agent already has ${SandboxRunPlaces.MAX_RUNS_PER_SLOT} commands running.\nhint: Wait for one to end, or stop one with `receptor job kill <id>` as the whole command.\n",
            truncated = false, outputPath = null, durationMs = 0, timedOut = false,
        )
        private val STOPPED = ExecResult(
            Exit.UNAVAILABLE,
            "receptor: ${Reason.UNAVAILABLE.key}: this agent's sandbox stopped before the command ended.\n",
            truncated = false, outputPath = null, durationMs = 0, timedOut = false,
        )
    }
}
