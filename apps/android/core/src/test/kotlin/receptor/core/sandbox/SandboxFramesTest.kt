package receptor.core.sandbox

import receptor.core.files.ViewOutcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SandboxFramesTest {
    @Test fun everyRunFrameRoundTrips() {
        val frames = listOf(
            SandboxRunFrame.Tick(5_000),
            SandboxRunFrame.JobStarted("jabc", "/data/home/.receptor/jobs/jabc/log"),
            SandboxRunFrame.JobEnded,
            SandboxRunFrame.Finished(0, "hi\n", truncated = false, outputPath = null, durationMs = 12, timedOut = false),
            SandboxRunFrame.Finished(124, "head…tail", truncated = true, outputPath = "/data/log", durationMs = 120_000, timedOut = true),
        )
        frames.forEach { assertEquals(it, SandboxRunFrame.parse(SandboxRunFrame.encode(it))) }
    }

    @Test fun aRunFrameNamesItsType() {
        assertEquals("""{"type":"tick","elapsedMs":5000}""", SandboxRunFrame.encode(SandboxRunFrame.Tick(5_000)))
        assertEquals("""{"type":"job_ended"}""", SandboxRunFrame.encode(SandboxRunFrame.JobEnded))
    }

    @Test fun holdsReadFilesAndUsageRoundTrip() {
        assertEquals(SandboxHold(held = true), SandboxHold.parse(SandboxHold(held = true).toJson()))
        assertEquals(SandboxReadFile("/data/home/a"), SandboxReadFile.parse(SandboxReadFile("/data/home/a").toJson()))
        assertEquals(SandboxUsage(1_234, 2, 3), SandboxUsage.parse(SandboxUsage(1_234, 2, 3).toJson()))
    }

    @Test fun aFileToReadNeedsAnAbsolutePath() {
        assertFailsWith<IllegalArgumentException> { SandboxReadFile.parse(SandboxReadFile("home/a").toJson()) }
    }

    @Test fun everyViewOutcomeRoundTrips() {
        val outcomes = listOf(
            ViewOutcome.OutsideRoots("/etc/x"), ViewOutcome.Missing("a"), ViewOutcome.Folder("d"), ViewOutcome.Unreadable("u"),
            ViewOutcome.Undecodable("i.png"), ViewOutcome.Binary("b", 42), ViewOutcome.InputRefused("crop is x,y,w,h in pixels"),
            ViewOutcome.Image("p.jpg", "image/jpeg", 100, 50, 200, 100, listOf(0, 0, 200, 100)),
            ViewOutcome.Image("p.jpg", "image/jpeg", 100, 50, 200, 100),
            ViewOutcome.Text(1, 200, more = true, cut = false),
        )
        outcomes.forEach { assertEquals(it, SandboxBinder.parse(ViewOutcome.serializer(), SandboxBinder.encode(ViewOutcome.serializer(), it))) }
    }

    @Test fun writeFileParsesAnAbsolutePathAndRejectsARelativeOne() {
        val request = SandboxWriteFile("/home/note.txt")
        assertEquals(request, SandboxWriteFile.parse(request.toJson()))
        assertFailsWith<IllegalArgumentException> { SandboxWriteFile.parse(SandboxWriteFile("note.txt").toJson()) }
    }
}
