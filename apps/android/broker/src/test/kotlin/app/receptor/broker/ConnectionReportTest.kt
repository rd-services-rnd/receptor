package app.receptor.broker

import app.receptor.uikit.page.Tone
import app.receptor.broker.ui.screens.settings.Check
import app.receptor.broker.ui.screens.settings.buildReportLines
import kotlin.test.Test
import kotlin.test.assertEquals
import receptor.core.history.HistoryEvent

class ConnectionReportTest {
    @Test fun `copy includes the stored event separately from existing checks`() {
        val checks = listOf("192.0.2.1", "/path", "message", "app label", "agent name", "Wi-Fi name",
            "connection id", "account id", "Authorization", "command").map { Check(it, Tone.Ok) }
        val event = HistoryEvent.RequestCancelled(42, null, 7)
        val report = buildReportLines(checks + Check("ok", Tone.Ok), listOf(event), "history") { it.text }
        assertEquals(checks.map { it.text } + "ok", report.substringBefore("history\n").lines().dropLast(1))
        assertEquals("${event.toRow()}\n", report.substringAfter("history\n"))
    }

    @Test fun `a full history copies the newest five hundred rows with exact milliseconds`() {
        val events = List(HistoryEvent.MAX_EVENTS) { HistoryEvent.ReplyStarted(it.toLong(), null, it * 123L) }
        val report = buildReportLines(emptyList(), events, "history") { it.text }
        assertEquals(events.takeLast(500).map { it.toRow() }, report.trimEnd().lines().drop(1))
    }
}
