package receptor.core.connection

import kotlin.test.Test
import kotlin.test.assertEquals

class ListenPortTest {
    @Test fun `every set of taken ports survives the heartbeat`() {
        for (ports in listOf(emptySet(), setOf(ListenPort.WEB_ADDRESS), ListenPort.entries.toSet())) {
            assertEquals(ports, ListenPort.parse(ListenPort.toWire(ports)))
        }
    }

    @Test fun `a report without ports, or with an unknown port, names none of them`() {
        assertEquals(emptySet(), ListenPort.parse(null))
        assertEquals(setOf(ListenPort.TAILNET), ListenPort.parse("elsewhere tailnet"))
    }
}
