package receptor.core.activity

import receptor.core.activity.ActivityBody.Content
import kotlin.test.Test
import kotlin.test.assertEquals

class ActivityBodyTest {
    @Test fun `no lines at all shows the empty state`() {
        assertEquals(Content.EMPTY, ActivityBody.decide(allLines = 0, matchingLines = 0, shownLines = 100, hasMoreRows = false).content)
    }

    @Test fun `lines that the filter hides show nothing matches`() {
        assertEquals(Content.NOTHING_MATCHES, ActivityBody.decide(allLines = 40, matchingLines = 0, shownLines = 100, hasMoreRows = false).content)
    }

    @Test fun `matching lines are shown and offer earlier while more remain`() {
        assertEquals(ActivityBody(Content.LINES, offersEarlier = true), ActivityBody.decide(40, 30, 100, hasMoreRows = true))
        assertEquals(ActivityBody(Content.LINES, offersEarlier = true), ActivityBody.decide(150, 150, 100, hasMoreRows = false))
        assertEquals(ActivityBody(Content.LINES, offersEarlier = false), ActivityBody.decide(40, 30, 100, hasMoreRows = false))
    }

    @Test fun `a filter with no match on this page still offers earlier while more rows remain`() {
        assertEquals(ActivityBody(Content.NOTHING_MATCHES, offersEarlier = true), ActivityBody.decide(100, 0, 100, hasMoreRows = true))
        assertEquals(ActivityBody(Content.NOTHING_MATCHES, offersEarlier = false), ActivityBody.decide(100, 0, 100, hasMoreRows = false))
    }

    @Test fun `a page whose rows make no lines still offers earlier while more rows remain`() {
        assertEquals(ActivityBody(Content.EMPTY, offersEarlier = true), ActivityBody.decide(0, 0, 100, hasMoreRows = true))
        assertEquals(ActivityBody(Content.EMPTY, offersEarlier = false), ActivityBody.decide(0, 0, 100, hasMoreRows = false))
    }
}
