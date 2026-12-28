package receptor.core.history

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import receptor.core.history.HistoryEvent.*

class HistoryRowsTest {
    private val first = "a".repeat(32)
    private val second = "b".repeat(32)

    @Test fun `only a known request with a normal reply omits its result label`() {
        val request = RequestArrived(1, first, Route.MCP)
        val end = ReplyEnded(201, first, 200, Outcome.OK)
        val complete = buildHistoryRows(listOf(request, end)).single()
        assertNull(complete.visibleResult)
        assertEquals(200L, complete.durationMs)
        assertEquals(end, buildHistoryRows(listOf(end)).single().event)
        for (outcome in Outcome.entries - Outcome.OK) {
            val failure = end.copy(outcome = outcome)
            assertEquals(failure, buildHistoryRows(listOf(request, failure)).single().visibleResult)
        }
    }

    @Test fun `interleaved requests show one outcome each without changing the report rows`() {
        val agent = RequestArrived(1, first, Route.MCP)
        val file = RequestArrived(2, second, Route.FILE)
        val end = ReplyEnded(101, first, 100, Outcome.OK)
        val cancel = RequestCancelled(80, second, 78)
        val events = listOf(agent, file, WorkChanged(3, first, Work.RUNNING), ReplyStarted(5, second, 3), cancel, end)
        val raw = events.map { it.toRow() }
        val rows = buildHistoryRows(events)
        assertEquals(listOf(HistoryRow(file, cancel), HistoryRow(agent, end)), rows)
        assertNull(rows.first().durationMs)
        assertEquals(100L, rows.last().durationMs)
        assertEquals(raw, events.map { it.toRow() })
    }

    @Test fun `a direct request shows its last state and then its outcome`() {
        val start = RequestArrived(1, null, Route.MCP)
        val waiting = WorkChanged(2, null, Work.WAITING_FOR_APPROVAL)
        val end = ReplyEnded(200, null, 199, Outcome.TIMED_OUT)
        assertEquals(HistoryRow(start, waiting), buildHistoryRows(listOf(start, waiting)).single())
        assertEquals(HistoryRow(start, end), buildHistoryRows(listOf(start, waiting, end)).single())
        assertEquals(HistoryRow(end), buildHistoryRows(listOf(end)).single())
    }

    @Test fun `overlapping direct requests never borrow a route from another request`() {
        val cancelled = RequestCancelled(4, null, 2)
        val failed = ReplyEnded(5, null, 4, Outcome.FAILED)
        val rows = buildHistoryRows(listOf(RequestArrived(1, null, Route.MCP), RequestArrived(2, null, Route.FILE), cancelled, failed))
        assertEquals(listOf(HistoryRow(failed), HistoryRow(cancelled)), rows)
    }
}
