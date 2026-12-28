package receptor.core.audit

import kotlin.test.Test
import kotlin.test.assertEquals

class AgentCallsTest {
    private var seq = 0L
    private fun entry(actor: String, action: AuditAction, outcome: String, ts: Long = 100) =
        AuditEntry(++seq, ts, actor, action.key, "{}", outcome, "", "")

    @Test fun `each exec call counts once, at the entry that opens it`() {
        val entries = listOf(
            entry("a", AuditAction.RUNTIME_EXEC, ExecAuditDetail.STARTED),
            entry("a", AuditAction.RUNTIME_EXEC, ExecAuditDetail.buildExitOutcome(0)),
            entry("a", AuditAction.RUNTIME_EXEC, ExecAuditDetail.JOB_STARTING),
            entry("a", AuditAction.RUNTIME_EXEC, ExecAuditDetail.buildJobOutcome("j1")),
            entry("a", AuditAction.RUNTIME_EXEC, ExecAuditDetail.JOB_ENDED),
        )
        assertEquals(mapOf("a" to 2), AgentCalls.countByConnectionSince(entries, sinceMs = 0))
    }

    @Test fun `a refused call still counts as a call`() {
        val entries = listOf(
            entry("a", AuditAction.RUNTIME_EXEC, ExecAuditDetail.buildRefusedOutcome("paused")),
            entry("a", AuditAction.RUNTIME_EXEC, ExecAuditDetail.REFUSED_WITHOUT_SHELL),
            entry("a", AuditAction.RUNTIME_VIEW, ExecAuditDetail.buildRefusedOutcome("hidden")),
        )
        assertEquals(mapOf("a" to 3), AgentCalls.countByConnectionSince(entries, sinceMs = 0))
    }

    @Test fun `each view counts once and calls are counted per connection`() {
        val entries = listOf(
            entry("a", AuditAction.RUNTIME_VIEW, "ok"),
            entry("b", AuditAction.RUNTIME_VIEW, "ok"),
            entry("b", AuditAction.RUNTIME_EXEC, ExecAuditDetail.STARTED),
        )
        assertEquals(mapOf("a" to 1, "b" to 2), AgentCalls.countByConnectionSince(entries, sinceMs = 0))
    }

    @Test fun `calls before the start and entries that aren't calls are left out`() {
        val entries = listOf(
            entry("a", AuditAction.RUNTIME_EXEC, ExecAuditDetail.STARTED, ts = 99),
            entry("a", AuditAction.RUNTIME_EXEC, ExecAuditDetail.STARTED, ts = 100),
            entry("a", AuditAction.CMD, "ok", ts = 100),
            entry("a", AuditAction.SMS_SEND, "ok", ts = 100),
        )
        assertEquals(mapOf("a" to 1), AgentCalls.countByConnectionSince(entries, sinceMs = 100))
    }
}
