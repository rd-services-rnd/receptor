package receptor.core.policy

import receptor.core.audit.ExecAuditDetail
import receptor.core.audit.StoredAuditDetail
import receptor.core.mcp.ReceptorCommandLine
import receptor.core.mcp.ToolName
import receptor.core.wire.PeerInstance

object RuntimeTaint {
    private sealed interface JobChange {
        data class Started(val callId: String) : JobChange
        data class Ended(val callId: String) : JobChange
    }

    fun markFromReport(
        sessions: Sessions,
        connectionId: String,
        tool: ToolName?,
        detail: String,
        outcome: String,
        runner: PeerInstance,
        recordInputFailure: (String) -> Unit,
    ) {
        if (ExecAuditDetail.isRefused(outcome)) return
        val parsed = StoredAuditDetail.parse(detail, recordInputFailure)
        when (val change = findJobChange(tool, parsed, outcome)) {
            is JobChange.Started -> sessions.markJobRunning(connectionId, change.callId, runner)
            is JobChange.Ended -> {
                sessions.markJobEnded(connectionId, change.callId)
                return
            }
            null -> Unit
        }
        find(tool, parsed)?.let { sessions.mark(connectionId, it) }
    }

    fun markTriggerScriptStarted(sessions: Sessions, connectionId: String, runId: String, command: String, runner: PeerInstance) {
        if (ReceptorCommandLine.isOneReceptorCommand(command)) return
        sessions.markJobRunning(connectionId, runId, runner)
        sessions.mark(connectionId, Taint.OwnProgram)
    }

    private fun find(tool: ToolName?, detail: StoredAuditDetail): Taint? = when (tool) {
        ToolName.VIEW -> Taint.ViewedFile
        ToolName.EXEC -> {
            val command = detail.findPrimitiveContent(ExecAuditDetail.COMMAND)
            if (command == null || !ReceptorCommandLine.isOneReceptorCommand(command)) Taint.OwnProgram else null
        }
        null -> null
    }

    private fun findJobChange(tool: ToolName?, detail: StoredAuditDetail, outcome: String): JobChange? {
        if (tool != ToolName.EXEC) return null
        val callId = detail.findPrimitiveContent(ExecAuditDetail.CALL) ?: return null
        return when (outcome) {
            ExecAuditDetail.JOB_STARTING -> JobChange.Started(callId)
            ExecAuditDetail.JOB_ENDED -> JobChange.Ended(callId)
            else -> null
        }
    }
}
