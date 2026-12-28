package receptor.core.activity

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ActivityPagingTest {
    @Test fun `a read that filled its row limit may have earlier rows even when they collapsed into fewer lines`() {
        assertTrue(ActivityPaging.hasMoreRows(rowsRead = 600, rowLimit = 600))
        assertFalse(ActivityPaging.hasMoreRows(rowsRead = 599, rowLimit = 600))
    }

    @Test fun `show earlier is offered while lines are hidden or earlier rows remain`() {
        assertTrue(ActivityPaging.offersEarlier(matchingLines = 150, shownLines = 100, hasMoreRows = false))
        assertTrue(ActivityPaging.offersEarlier(matchingLines = 40, shownLines = 100, hasMoreRows = true))
        assertFalse(ActivityPaging.offersEarlier(matchingLines = 100, shownLines = 100, hasMoreRows = false))
    }

    @Test fun `showing earlier reads more rows only once every matching line is already shown`() {
        assertEquals(600, ActivityPaging.nextRowLimit(matchingLines = 300, nextShownLines = 200, rowLimit = 600))
        assertEquals(1_200, ActivityPaging.nextRowLimit(matchingLines = 150, nextShownLines = 200, rowLimit = 600))
    }

    @Test fun `each page shows a hundred more lines`() {
        assertEquals(200, ActivityPaging.nextShownLines(100))
    }
}
