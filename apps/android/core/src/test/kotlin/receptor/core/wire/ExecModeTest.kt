package receptor.core.wire

import kotlin.test.Test
import kotlin.test.assertEquals

class ExecModeTest {
    @Test fun eachModeKeepsItsWireName() {
        assertEquals(listOf("shell", "receptor"), ExecMode.entries.map { it.key })
    }
}
