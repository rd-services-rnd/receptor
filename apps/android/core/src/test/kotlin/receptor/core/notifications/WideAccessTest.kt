package receptor.core.notifications

import receptor.core.policy.AgentMode
import receptor.core.policy.ModeText
import receptor.core.prefs.StoredWideAccess
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WideAccessTest {
    private val day = 86_400_000L
    private val start = 1_000L

    @Test fun `the first check-in is due two weeks after the access began`() {
        val access = WideAccess.buildStarted(start)
        assertFalse(access.isCheckInDue(start + 14 * day - 1))
        assertTrue(access.isCheckInDue(start + 14 * day))
    }

    @Test fun `each later check-in is due thirty days after the last and keeps the start date`() {
        val shownAt = start + 20 * day
        val access = WideAccess.buildStarted(start).toCheckedIn(shownAt)
        assertFalse(access.isCheckInDue(shownAt + 30 * day - 1))
        assertTrue(access.isCheckInDue(shownAt + 30 * day))
        assertEquals(start, access.sinceMs)
    }

    @Test fun `access of unknown age waits two weeks and claims no start date`() {
        val access = WideAccess.buildWithUnknownStart(start)
        assertNull(access.sinceMs)
        assertEquals(start + 14 * day, access.checkInAtMs)
    }

    @Test fun `only Autopilot, Full access and a Custom just as open send without asking after reading`() {
        assertEquals(
            listOf(AgentMode.AUTOPILOT, AgentMode.FULL_ACCESS),
            AgentMode.entries.filter { it.settings.sendsUnaskedAfterReading },
        )
        assertTrue(AgentMode.TRUSTED.settings.copy(asksAfterReading = false).sendsUnaskedAfterReading)
        assertFalse(AgentMode.CAREFUL.settings.copy(asksAfterReading = false).sendsUnaskedAfterReading)
    }

    @Test fun `access is named by its mode, or as custom when it matches none`() {
        assertEquals("Full access", ModeText.toAccessName(AgentMode.FULL_ACCESS.settings))
        assertEquals("Custom access", ModeText.toAccessName(AgentMode.TRUSTED.settings.copy(asksAfterReading = false)))
    }

    @Test fun `stored access reads back unchanged and an unreadable value is recorded`() {
        val failures = mutableListOf<String>()
        for (access in listOf(WideAccess.buildStarted(start), WideAccess.buildWithUnknownStart(start))) {
            assertEquals(access, StoredWideAccess.parse(StoredWideAccess.toStored(access), failures::add))
        }
        assertNull(StoredWideAccess.parse(null, failures::add))
        assertEquals(emptyList(), failures)
        assertNull(StoredWideAccess.parse("{", failures::add))
        assertEquals(listOf("Invalid stored wide access"), failures)
    }
}
