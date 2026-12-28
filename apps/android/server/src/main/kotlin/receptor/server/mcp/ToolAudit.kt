package receptor.server.mcp

import receptor.core.mcp.Principal
import receptor.core.mcp.ToolName

fun interface ToolAudit {
    suspend fun record(principal: Principal, tool: ToolName, detail: String, outcome: String)

    suspend fun recordBeforeRunning(principal: Principal, tool: ToolName, detail: String, outcome: String): ToolAdmission {
        record(principal, tool, detail, outcome)
        return ToolAdmission.Recorded
    }

    suspend fun callSummary(callId: String): CallSummary? = null

    suspend fun waiting(connectionId: String, callId: String? = null): String? = null
}
