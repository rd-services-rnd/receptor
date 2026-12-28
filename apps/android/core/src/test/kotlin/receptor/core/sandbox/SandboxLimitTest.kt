package receptor.core.sandbox

import receptor.core.Exit
import receptor.core.cli.Reason
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SandboxLimitTest {
    @Test fun theDefaultLimitIsOneGigabyte() {
        assertEquals(1_000_000_000L, SandboxLimit.DEFAULT.bytes)
        assertEquals(listOf(1, 2, 5), SandboxLimit.entries.map { it.gigabytes })
    }

    @Test fun aSandboxIsFullFromTheLimitUp() {
        assertFalse(SandboxLimit.ONE_GB.isFull(SandboxUsage(999_999_999L, 0, 3)))
        assertTrue(SandboxLimit.ONE_GB.isFull(SandboxUsage(1_000_000_000L, 0, 3)))
        assertFalse(SandboxLimit.TWO_GB.isFull(SandboxUsage(1_500_000_000L, 2, 3)))
        assertTrue(SandboxLimit.FIVE_GB.isFull(SandboxUsage(6_000_000_000L, 0, 3)))
    }

    @Test fun onlyARaiseIsWider() {
        assertTrue(SandboxLimit.TWO_GB.isRaiseFrom(SandboxLimit.ONE_GB))
        assertFalse(SandboxLimit.ONE_GB.isRaiseFrom(SandboxLimit.FIVE_GB))
        assertFalse(SandboxLimit.TWO_GB.isRaiseFrom(SandboxLimit.TWO_GB))
    }

    @Test fun storedKeysReadBackAndAnUnknownKeyIsNotALimit() {
        SandboxLimit.entries.forEach { assertEquals(it, SandboxLimit.find(it.key)) }
        assertNull(SandboxLimit.find("3gb"))
        assertNull(SandboxLimit.find(null))
    }

    @Test fun aFullSandboxRefusesWithSandboxFullAndExit69() {
        val refusal = SandboxFull.buildRefusal("Sam")
        assertEquals(Reason.SANDBOX_FULL, refusal.refusal)
        assertEquals("sandbox-full", refusal.reason)
        assertEquals(Exit.UNAVAILABLE, refusal.code)
        assertEquals(69, refusal.code)
        assertEquals("This agent's sandbox is full.", refusal.message)
        assertEquals("Ask Sam to raise its limit, or to delete its sandbox, in Receptor.", refusal.hint)
    }
}
