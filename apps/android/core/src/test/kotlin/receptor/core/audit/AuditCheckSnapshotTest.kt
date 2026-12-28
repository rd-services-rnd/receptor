package receptor.core.audit

import kotlin.test.Test
import kotlin.test.assertEquals
import receptor.core.Clock

class AuditCheckSnapshotTest {
    @Test fun `a check stores the number of entries and the time, or the first broken entry with no time`() {
        for (entries in listOf(0L, 1L, 20L, Long.MAX_VALUE)) for (bad in listOf(null, 0L, 1L, Long.MAX_VALUE)) for (now in listOf(0L, 1234L, Long.MAX_VALUE)) {
            assertEquals(listOf("verify", "clock", "store:ok $entries $now"), listCalls(AuditLog.Verification(true, entries, bad), now))
            assertEquals(listOf("verify", "store:broken $bad"), listCalls(AuditLog.Verification(false, entries, bad), now))
        }
    }

    private fun listCalls(verification: AuditLog.Verification, now: Long): List<String> {
        val calls = mutableListOf<String>()
        val check = AuditCheck({ calls += "verify"; verification }, Clock { calls += "clock"; now }) { calls += "store:$it" }
        assertEquals(verification, check.verifyAndStore())
        return calls
    }
}
