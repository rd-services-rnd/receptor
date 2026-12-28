package receptor.shell

import kotlinx.coroutines.test.runTest
import receptor.core.Clip
import receptor.core.Clock
import receptor.core.Exit
import receptor.core.testIds
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExecOutputTest {
    private val root: File = Files.createTempDirectory("receptor-exec-output-test").toFile()
    private val folders = ShellFolders(File(root, "home"), File(root, "tmp"))

    @AfterTest fun deleteRoot() {
        root.deleteRecursively()
    }

    @Test fun outputWithinLimitDeletesLogAndReturnsFullText() {
        val runId = ExecOutput.createRunId(folders, Clock { 10_000L }, testIds())
        val log = ExecOutput.logFile(folders, runId)
        log.writeText("hello\n")

        val result = ExecOutput.finish(Exit.OK, log, durationMs = 12, timedOut = false, recordFailure = { error(it) })

        assertEquals(Exit.OK, result.exitCode)
        assertEquals("hello\n", result.output)
        assertFalse(result.truncated)
        assertNull(result.outputPath)
        assertEquals(12, result.durationMs)
        assertFalse(result.timedOut)
        assertFalse(log.exists())
    }

    @Test fun outputOverLimitKeepsLogAndClipsHeadAndTail() {
        val runId = ExecOutput.createRunId(folders, Clock { 10_000L }, testIds())
        val log = ExecOutput.logFile(folders, runId)
        val raw = "A".repeat(Clip.DEFAULT_LIMIT) + "Z".repeat(500)
        log.writeText(raw)

        val result = ExecOutput.finish(Exit.OK, log, durationMs = 25, timedOut = false, recordFailure = { error(it) })

        assertEquals(Exit.OK, result.exitCode)
        assertTrue(result.truncated)
        assertEquals(log.absolutePath, result.outputPath)
        assertTrue(log.exists())
        assertEquals(raw, log.readText())
        assertTrue(result.output.startsWith("A".repeat(100)))
        assertTrue(result.output.endsWith("Z".repeat(100)))
        assertTrue(result.output.contains("bytes cut; full output in output_path"))
    }

    @Test fun heldPausesTimeoutCountdownWhileTicksStillFire() = runTest {
        var now = 0L
        var holdChecks = 0
        val ticks = mutableListOf<Long>()
        val finished = ExecWait.await(
            timeoutMs = 2_000L,
            held = {
                holdChecks++
                holdChecks <= 5
            },
            onTick = { ticks += it },
            recordFailure = { error(it) },
            clock = Clock { now },
            holdPollMs = 1_000L,
            tickMs = 5_000L,
        ) { sliceMs ->
            now += sliceMs
            false
        }

        assertFalse(finished)
        assertEquals(7_000L, now)
        assertEquals(listOf(5_000L), ticks)
        assertNotNull(ticks.singleOrNull())
    }

    @Test fun awaitReturnsTrueImmediatelyWhenSliceCompletes() = runTest {
        var now = 0L
        val ticks = mutableListOf<Long>()
        val finished = ExecWait.await(
            timeoutMs = 5_000L,
            held = { error("held must not run after completion") },
            onTick = { ticks += it },
            recordFailure = { error(it) },
            clock = Clock { now },
            holdPollMs = 1_000L,
            tickMs = 5_000L,
        ) {
            now += 15L
            true
        }

        assertTrue(finished)
        assertEquals(emptyList(), ticks)
    }
}
