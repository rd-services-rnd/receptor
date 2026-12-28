package receptor.core.update

import receptor.core.update.UpdateFeedFixtures.buildEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class UpdateFeedCheckTest {
    private val failures = mutableListOf<String>()

    @Test fun `every feed result survives being stored and read back`() {
        listOf(UpdateFeedResult.Found(buildEntry()), UpdateFeedResult.NoFeed, UpdateFeedResult.Refused, UpdateFeedResult.Failed).forEach {
            val check = UpdateFeedCheck(it, checkedAtMs = 1_764_000_000_000)
            assertEquals(check, UpdateFeedCheck.parseStored(check.toStored(), failures::add))
        }
        assertEquals(emptyList(), failures)
    }

    @Test fun `nothing stored is no check`() {
        assertNull(UpdateFeedCheck.parseStored(null, failures::add))
        assertEquals(emptyList(), failures)
    }

    @Test fun `a damaged row is no check and leaves a log line`() {
        listOf("", "not json", """{"checked_at":1}""", """{"checked_at":"x","result":{"result":"no_feed"}}""", """{"checked_at":1,"result":{"result":"maybe"}}""").forEach {
            assertNull(UpdateFeedCheck.parseStored(it, failures::add), it)
        }
        assertEquals(List(5) { "Stored update feed check parsing failed" }, failures)
    }
}
