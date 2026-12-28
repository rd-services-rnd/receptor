package receptor.core.sandbox

import receptor.core.constantNamesFollowingKeys
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SandboxCallTest {
    @Test fun eachCallIsNamedAfterItsKey() {
        assertEquals(SandboxCall.entries.map { it.name }, constantNamesFollowingKeys(SandboxCall.entries, SandboxCall::key))
    }

    @Test fun eachCallHasItsOwnCodeAndIsFoundByIt() {
        assertEquals(SandboxCall.entries.size, SandboxCall.entries.map { it.code }.toSet().size)
        SandboxCall.entries.forEach { assertEquals(it, SandboxCall.find(it.code)) }
        assertNull(SandboxCall.find(0))
        assertNull(SandboxCall.find(99))
    }

    @Test fun onlyStreamingAndFileCallsTransferDescriptors() {
        assertEquals(setOf(SandboxCall.RUN, SandboxCall.VIEW, SandboxCall.DISCARD_FILE, SandboxCall.IMPORT_HOME), SandboxCall.entries.filter { it.takesFd }.toSet())
        assertEquals(setOf(SandboxCall.READ_FILE, SandboxCall.WRITE_FILE, SandboxCall.EXPORT_HOME), SandboxCall.entries.filter { it.repliesFd }.toSet())
        assertEquals(setOf(SandboxCall.EGRESS_ATTACH), SandboxCall.entries.filter { it.takesBinder }.toSet())
    }
}
