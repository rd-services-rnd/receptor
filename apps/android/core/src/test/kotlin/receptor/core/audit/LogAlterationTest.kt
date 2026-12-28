package receptor.core.audit

import receptor.core.Clock
import kotlin.test.Test
import kotlin.test.assertEquals

class LogAlterationTest {
    private fun storedAfter(verification: AuditLog.Verification): String {
        var stored = ""
        AuditCheck({ verification }, Clock { 1234L }) { stored = it }.verifyAndStore()
        return stored
    }

    @Test fun `a whole log or one never checked is not altered`() {
        assertEquals(null, LogAlteration.find(storedAfter(AuditLog.Verification(true, 20L, null))))
        assertEquals(null, LogAlteration.find(""))
    }

    @Test fun `an altered log gives the first entry that can't be trusted`() {
        assertEquals(LogAlteration(7L), LogAlteration.find(storedAfter(AuditLog.Verification(false, 20L, 7L))))
    }

    @Test fun `an altered log with no entry number is still altered`() {
        assertEquals(LogAlteration(null), LogAlteration.find(storedAfter(AuditLog.Verification(false, 20L, null))))
    }
}
