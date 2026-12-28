package receptor.core.activity

import receptor.core.files.LinkKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ActivityLinkTest {
    private val link = ActivityLink("id", "c1", LinkKind.Known.SHARE, expiresAtMs = 1_000, isOnce = true, device = null, end = null)

    @Test fun `a link works up to its last moment`() {
        assertEquals(ActivityLinkState.Working, ActivityLinkState.find(link, 1_000))
        assertEquals(ActivityLinkState.Expired, ActivityLinkState.find(link, 1_001))
    }

    @Test fun `a link that ended early says how even after its time has passed`() {
        val end = LinkEnd(LinkEndCause.OWNER, 500)
        assertEquals(ActivityLinkState.Ended(end), ActivityLinkState.find(link.copy(end = end), 2_000))
    }

    @Test fun `every cause is found by its stored word and an unknown word is not`() {
        LinkEndCause.entries.forEach { assertEquals(it, LinkEndCause.find(it.stored)) }
        assertNull(LinkEndCause.find("other"))
    }
}
