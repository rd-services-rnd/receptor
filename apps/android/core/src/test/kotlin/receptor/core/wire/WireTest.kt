package receptor.core.wire

import kotlin.test.Test
import kotlin.test.assertEquals

class WireTest {
    @Test
    fun `the command operation keeps its wire name`() {
        assertEquals("cmd", Wire.OP_COMMAND)
    }

    @Test
    fun `the broker accepts an attach with the answer one`() {
        assertEquals(1, Wire.ATTACH_ACCEPTED)
        assertEquals(0, Wire.ATTACH_REFUSED)
    }
}
