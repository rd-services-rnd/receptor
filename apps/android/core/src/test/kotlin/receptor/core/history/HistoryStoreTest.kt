package receptor.core.history

import kotlin.test.*
import kotlinx.coroutines.test.runTest
import receptor.core.Clock

class HistoryStoreTest {
    private var now = HistoryEvent.RETENTION_MS
    private val clock = Clock { now }
    private var disk = emptyList<String>()
    private val failures = mutableListOf<String>()

    @Test fun `first start without a file keeps only the newest rows and idle expiry reaches disk`() = runTest {
        val store = HistoryStore(backgroundScope, clock, failures::add, { disk }, { disk += it }, { disk = it })
        repeat(HistoryEvent.MAX_EVENTS + 1) {
            store.history.record { HistoryEvent.SocketOpened(it, -1) }
            now++
            if (it % 500 == 0) testScheduler.runCurrent()
        }
        assertEquals(1_801, disk.size)
        assertEquals(HistoryEvent.RETENTION_MS + 200, store.events.value.first().atMs)
        now += HistoryEvent.RETENTION_MS
        store.prune()
        testScheduler.runCurrent()
        assertTrue(disk.isEmpty())
        assertTrue(store.events.value.isEmpty())
        assertTrue(failures.isEmpty())
    }

    @Test fun `startup keeps readable rows and clear persists before confirmation`() = runTest {
        val saved = HistoryEvent.PowerChanged(now, false, false)
        disk = listOf("broken", saved.toRow())
        val store = HistoryStore(backgroundScope, clock, failures::add, { disk }, { disk += it }, { disk = it })
        testScheduler.runCurrent()
        assertEquals(listOf(saved.toRow()), disk)
        assertEquals(1, failures.size)
        assertTrue(store.clear())
        assertTrue(disk.isEmpty())
        assertTrue(store.events.value.isEmpty())
    }

    @Test fun `storage failure does not escape the request or confirm a failed clear`() = runTest {
        val store = HistoryStore(backgroundScope, clock, failures::add, { disk }, { error("disk full") }, { error("disk full") })
        store.history.record { HistoryEvent.SocketOpened(it, null) }
        testScheduler.runCurrent()
        assertFalse(store.clear())
        assertEquals(2, failures.size)
    }

    @Test fun `writes prune in batches and repair only a torn last row`() = runTest {
        var rewrites = 0
        fun open() = HistoryStore(backgroundScope, clock, failures::add, { disk }, { disk += it }, {
            rewrites++
            disk = it
        })
        val store = open()
        repeat(HistoryEvent.MAX_EVENTS + 1_000) {
            now++
            store.history.record { HistoryEvent.SocketOpened(it, null) }
            testScheduler.runCurrent()
        }
        assertEquals(5, rewrites)
        val complete = disk
        assertEquals(HistoryEvent.MAX_EVENTS, complete.size)
        assertEquals(HistoryEvent.RETENTION_MS + 1_001, store.events.value.first().atMs)
        disk += complete.last().dropLast(2)
        val reopened = open()
        testScheduler.runCurrent()
        assertEquals(6, rewrites)
        assertEquals(complete, disk)
        assertEquals(complete, reopened.events.value.map { it.toRow() })
        assertEquals(1, failures.size)
    }

    @Test fun `elapsed time includes sleep despite a change to wall time`() {
        var elapsed = 10L
        val rows = mutableListOf<HistoryEvent>()
        val history = History(clock, Clock { elapsed }) { rows.add(it) }
        val trace = RequestTrace(history, null, HistoryEvent.Route.MCP)
        now -= 1_000
        elapsed += 90_000
        trace.reply(200)
        elapsed += 12
        trace.end()
        assertEquals(90_000L, rows.filterIsInstance<HistoryEvent.ReplyStarted>().single().afterMs)
        assertEquals(90_012L, rows.filterIsInstance<HistoryEvent.ReplyEnded>().single().durationMs)
    }
}
