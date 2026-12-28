package app.receptor.broker

import app.receptor.uikit.page.Tone
import app.receptor.broker.ui.screens.settings.Check
import app.receptor.broker.ui.screens.settings.buildReportLines
import app.receptor.broker.ui.screens.settings.toReportFileName
import app.receptor.broker.ui.screens.settings.writeOnlyReport
import java.nio.file.Files
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import receptor.core.history.HistoryEvent

class ConnectionReportTest {
    @Test fun `the report includes the stored event separately from existing checks`() {
        val checks = listOf("192.0.2.1", "/path", "message", "app label", "agent name", "Wi-Fi name",
            "connection id", "account id", "Authorization", "command").map { Check(it, Tone.Ok) }
        val event = HistoryEvent.RequestCancelled(42, null, 7)
        val report = buildReportLines(checks + Check("ok", Tone.Ok), listOf(event), "history") { it.text }
        assertEquals(checks.map { it.text } + "ok", report.substringBefore("history\n").lines().dropLast(1))
        assertEquals("${event.toRow()}\n", report.substringAfter("history\n"))
    }

    @Test fun `the report keeps every stored row with exact milliseconds`() {
        val events = List(HistoryEvent.MAX_EVENTS) { HistoryEvent.ReplyStarted(it.toLong(), null, it * 123L) }
        val report = buildReportLines(emptyList(), events, "history") { it.text }
        assertEquals(events.map { it.toRow() }, report.trimEnd().lines().drop(1))
    }

    @Test fun `the file is named for the minute it was made`() {
        assertEquals("Receptor report 2026-12-28 16.20.txt", toReportFileName(LocalDateTime.of(2026, 12, 28, 16, 20, 59)))
    }

    @Test fun `only the newest report stays on the phone`() {
        val folder = Files.createTempDirectory("reports").toFile()
        try {
            val first = writeOnlyReport(folder, "report.txt", "first")
            val second = writeOnlyReport(folder, "report.txt", "second")
            assertEquals(false, first.exists())
            assertEquals(listOf(second), folder.walk().filter { it.isFile }.toList())
            assertEquals("second", second.readText())
        } finally {
            folder.deleteRecursively()
        }
    }
}
