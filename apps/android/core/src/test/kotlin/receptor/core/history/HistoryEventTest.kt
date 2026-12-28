package receptor.core.history

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.serialization.json.*
import receptor.core.Clock
import receptor.core.history.HistoryEvent.*

class HistoryEventTest {
    private fun recordFileRequest(block: (RequestTrace) -> Unit): List<HistoryEvent> {
        val events = mutableListOf<HistoryEvent>()
        var time = 10L
        block(RequestTrace(History(Clock { time++ }) { events.add(it) }, "0".repeat(32), Route.FILE))
        return events
    }

    @Test fun `a file link that is not found leaves nothing in the history`() {
        assertEquals(emptyList(), recordFileRequest { it.reply(404); it.end() })
        assertEquals(emptyList(), recordFileRequest { it.cancel() })
    }

    @Test fun `a file link that answers keeps its arrival time and its result`() {
        val sent = recordFileRequest { it.reply(200); it.end() }
        assertEquals(listOf(HistoryEvent.RequestArrived::class, HistoryEvent.ReplyStarted::class, HistoryEvent.ReplyEnded::class), sent.map { it::class })
        assertEquals(listOf(11L, 13L), sent.take(2).map { it.atMs })
        assertEquals(2, recordFileRequest { it.end(HistoryEvent.Outcome.FAILED) }.size)
        assertEquals(2, recordFileRequest { it.reply(410); it.cancel() }.count { event -> event !is HistoryEvent.ReplyStarted })
    }

    private val spec = Json.parseToJsonElement(File("../../../protocol/connection-history.json").readText()).jsonObject
    private fun JsonElement.names() = jsonArray.map { it.jsonPrimitive.content }.toSet()

    @Test fun `every Android row has exactly the protocol fields and round trips`() {
        val rows = listOf(
            ProcessStarted(1, LastStop.UNKNOWN), SocketOpened(1, null), SocketClosed(1, Reason.REPLACED, null, 12),
            NetworkChanged(1, Network.NONE, false), RequestArrived(1, null, Route.MCP), ReplyStarted(1, null, 0),
            ReplyEnded(1, null, 4, Outcome.OK), RequestCancelled(1, null, 2), WorkChanged(1, null, Work.RUNNING),
            SignInRenewal(1, Renewal.STARTED), ModuleCalled(1, Module.SCREEN, Outcome.OK, 45), PowerChanged(1, true, false),
        )
        val events = spec.getValue("events").jsonObject
        val nullable = mutableSetOf<String>()
        val names = rows.map { event ->
            val row = event.toRow()
            assertEquals(event, HistoryEvent.parse(row) { error(it) })
            val fields = Json.parseToJsonElement(row).jsonObject
            val name = fields.getValue("event").jsonPrimitive.content
            assertEquals(spec.getValue("common").names() + events.getValue(name).names(), fields.keys)
            nullable.addAll(fields.filterValues { it is JsonNull }.keys)
            name
        }
        assertEquals(events.keys - spec.getValue("platformOnly").jsonObject.getValue("ios").names(), names.toSet())
        assertEquals(spec.getValue("nullable").names(), nullable)
        assertEquals(spec.getValue("maxEvents").jsonPrimitive.int, HistoryEvent.MAX_EVENTS)
        assertEquals(spec.getValue("retentionDays").jsonPrimitive.long * 86_400_000, HistoryEvent.RETENTION_MS)
    }

    @Test fun `only Android protocol values are emitted`() {
        val actual = mapOf(
            "lastStop" to LastStop.entries.map { ProcessStarted(1, it) },
            "reason" to Reason.entries.map { SocketClosed(1, it, null, 0) },
            "network" to Network.entries.map { NetworkChanged(1, it, false) },
            "route" to Route.entries.map { RequestArrived(1, null, it) },
            "outcome" to Outcome.entries.map { ReplyEnded(1, null, 0, it) },
            "work" to Work.entries.map { WorkChanged(1, null, it) },
            "renewal" to Renewal.entries.map { SignInRenewal(1, it) },
            "module" to Module.entries.map { ModuleCalled(1, it, Outcome.OK, 0) },
        )
        val values = spec.getValue("values").jsonObject
        assertEquals(values.keys - "wake", actual.keys)
        actual.forEach { (key, rows) ->
            val expected = values.getValue(key).names() - "backgrounded"
            assertEquals(expected, rows.map { Json.parseToJsonElement(it.toRow()).jsonObject.getValue(key).jsonPrimitive.content }.toSet())
        }
    }

    @Test fun `an invalid id cannot escape and a timeout ends the request once`() {
        val events = mutableListOf<HistoryEvent>()
        val trace = RequestTrace(History(Clock { 10 }) { events.add(it) }, "private", Route.MCP)
        trace.reply(200)
        trace.timeout()
        trace.end()
        trace.cancel()
        assertNull(events.filterIsInstance<RequestArrived>().single().requestId)
        assertEquals(Outcome.TIMED_OUT, events.filterIsInstance<ReplyEnded>().single().outcome)
        assertEquals(3, events.size)
    }

    @Test fun `untrusted stored fields never reach diagnostics or the failure log`() {
        val errors = mutableListOf<String>()
        val row = RequestArrived(1, null, Route.MCP).toRow()
        for (bad in listOf("broken", row.replace("null", "\"private\""), row.dropLast(1) + ",\"text\":\"private\"}")) {
            assertNull(HistoryEvent.parse(bad, errors::add))
        }
        assertEquals(List(3) { "Unreadable connection history row" }, errors)
    }
}
