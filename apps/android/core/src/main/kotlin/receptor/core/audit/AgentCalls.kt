package receptor.core.audit

import receptor.core.mcp.ToolName

object AgentCalls {
    val ACTIONS = setOf(AuditAction.RUNTIME_EXEC.key, AuditAction.RUNTIME_VIEW.key)
    private val EXEC_CALL_OPENINGS = setOf(ExecAuditDetail.STARTED, ExecAuditDetail.JOB_STARTING)

    fun isRecordedCall(tool: ToolName?, outcome: String): Boolean = when (tool) {
        ToolName.VIEW -> !ExecAuditDetail.isRefused(outcome)
        ToolName.EXEC -> outcome in EXEC_CALL_OPENINGS
        null -> false
    }

    private fun isCallOpening(entry: AuditEntry): Boolean = when (entry.action) {
        AuditAction.RUNTIME_VIEW.key -> true
        AuditAction.RUNTIME_EXEC.key -> entry.outcome in EXEC_CALL_OPENINGS || ExecAuditDetail.isRefused(entry.outcome)
        else -> false
    }

    fun countByConnectionSince(entries: List<AuditEntry>, sinceMs: Long): Map<String, Int> =
        entries.filter { it.ts >= sinceMs && isCallOpening(it) }.groupingBy { it.actor }.eachCount()
}
