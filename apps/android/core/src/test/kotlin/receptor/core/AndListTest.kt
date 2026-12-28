package receptor.core

import kotlin.test.Test
import kotlin.test.assertEquals

class AndListTest {
    @Test fun `a list reads with commas and a final and`() {
        assertEquals("", emptyList<String>().toAndList())
        assertEquals(":00", listOf(":00").toAndList())
        assertEquals(":00 and :40", listOf(":00", ":40").toAndList())
        assertEquals(":00, :25 and :50", listOf(":00", ":25", ":50").toAndList())
    }
}
