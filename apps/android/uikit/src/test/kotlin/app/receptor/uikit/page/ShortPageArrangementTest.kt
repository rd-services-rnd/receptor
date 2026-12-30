package app.receptor.uikit.page

import kotlin.test.Test
import kotlin.test.assertEquals

class ShortPageArrangementTest {
    @Test fun `unused space is split slightly in favour of the space below`() {
        assertEquals(45, toSpaceAbove(room = 1_000, content = 900))
        assertEquals(225, toSpaceAbove(room = 1_000, content = 500))
    }

    @Test fun `a page with no room to spare starts at the top`() {
        assertEquals(0, toSpaceAbove(room = 1_000, content = 1_000))
        assertEquals(0, toSpaceAbove(room = 1_000, content = 1_400))
    }
}
