package receptor.core.prefs

import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxSlot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StoredSandboxTest {
    @Test fun anAssignmentKeepsItsSlotAndUid() {
        val assignment = SandboxAssignment(SandboxSlot.ONLINE2, 10_321, "a1")
        val stored = StoredSandbox.toStored(assignment)
        assertEquals("""{"slot":"online2","uid":10321,"id":"a1"}""", stored)
        assertEquals(assignment, StoredSandbox.parse(stored) {})
    }

    @Test fun anUnreadableOrUnknownSlotIsNoAssignmentAndIsLogged() {
        val failures = mutableListOf<String>()
        assertNull(StoredSandbox.parse("""{"slot":"offline9","uid":1}""", failures::add))
        assertNull(StoredSandbox.parse("not json", failures::add))
        assertNull(StoredSandbox.parse(null, failures::add))
        assertEquals(List(2) { "Invalid stored sandbox assignment" }, failures)
    }
}
