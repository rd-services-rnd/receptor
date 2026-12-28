package receptor.core.sandbox

import receptor.core.policy.CodeAccess
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class SandboxAssignmentTest {
    @Test fun offlineCodeFitsOfflineSlotsAndOnlineCodeFitsOnlineSlots() {
        assertEquals(SandboxSlot.entries.filter { !it.hasInternet }, SandboxSlot.entries.filter { SandboxAssignment.fits(it, CodeAccess.OFFLINE) })
        assertEquals(SandboxSlot.entries.filter { it.hasInternet }, SandboxSlot.entries.filter { SandboxAssignment.fits(it, CodeAccess.ONLINE) })
    }

    @Test fun anAgentWithoutCodeFitsNoSlot() {
        assertFalse(SandboxSlot.entries.any { SandboxAssignment.fits(it, CodeAccess.NONE) })
    }
}
