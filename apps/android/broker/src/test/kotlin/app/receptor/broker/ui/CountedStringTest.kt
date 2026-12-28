package app.receptor.broker.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class CountedStringTest {
    private val one = 1001
    private val other = 1002

    @Test fun `exactly one count chooses the singular string`() {
        assertEquals(one, toCountedStringId(one, other, 1))
    }

    @Test fun `every other count chooses the plural string whatever the phone's language`() {
        for (count in listOf(-1, 0, 2, 3, 11, 21, 101, Int.MAX_VALUE, Int.MIN_VALUE)) {
            assertEquals(other, toCountedStringId(one, other, count), "count $count")
        }
    }
}
