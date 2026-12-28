package app.receptor.broker.connection

import kotlin.test.Test
import kotlin.test.assertEquals
import receptor.core.Clock
import receptor.core.history.History
import receptor.core.history.HistoryEvent

class PowerHistoryTest {
    @Test fun `only changes from normal power are recorded even when broadcasts repeat`() {
        val rows = mutableListOf<HistoryEvent>()
        var time = 0L
        val power = PowerHistory(History(Clock { ++time }) { rows.add(it) })
        power.record(false, false)
        power.record(false, false)
        power.record(true, false)
        power.record(true, false)
        power.record(true, true)
        power.record(false, true)
        power.record(false, false)
        power.record(false, false)
        assertEquals(listOf<HistoryEvent>(
            HistoryEvent.PowerChanged(1, true, false),
            HistoryEvent.PowerChanged(2, true, true),
            HistoryEvent.PowerChanged(3, false, true),
            HistoryEvent.PowerChanged(4, false, false),
        ), rows)
    }
}
