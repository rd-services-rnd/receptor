package receptor.core.sandbox

import receptor.core.constantNamesFollowingKeys
import receptor.core.wire.Wire
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SandboxSlotTest {
    @Test fun eachSlotIsNamedAfterItsKey() {
        assertEquals(SandboxSlot.entries.map { it.name }, constantNamesFollowingKeys(SandboxSlot.entries, SandboxSlot::key))
    }

    @Test fun thereAreFourSlotsWithoutTheInternetAndFourWithIt() {
        assertEquals(mapOf(false to 4, true to 4), SandboxSlot.entries.groupingBy { it.hasInternet }.eachCount())
    }

    @Test fun aSlotsSocketIsNamedAfterItsPackage() {
        SandboxSlot.entries.forEach { assertEquals(it.packageName, it.socketName) }
        assertEquals("app.receptor.sandbox.online2", SandboxSlot.ONLINE2.socketName)
    }

    @Test fun theCliReachesASlotsSocketInTheAbstractNamespace() {
        assertEquals("@app.receptor.sandbox.offline1", Wire.toSocketVariableValue(SandboxSlot.OFFLINE1.socketName))
    }

    @Test fun aSlotIsFoundOnlyByItsExactPackage() {
        SandboxSlot.entries.forEach { assertEquals(it, SandboxSlot.findByPackage(it.packageName)) }
        assertNull(SandboxSlot.findByPackage("app.receptor.sandbox.online5"))
        assertNull(SandboxSlot.findByPackage("offline1"))
        assertNull(SandboxSlot.findByPackage("app.receptor.runtime"))
    }
}
