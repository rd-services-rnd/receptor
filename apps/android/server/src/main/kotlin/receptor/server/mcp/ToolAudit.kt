package receptor.server.mcp

import receptor.core.mcp.Principal
import receptor.core.mcp.ToolName

fun interface SessionPhotoViewer {
    fun view(principal: Principal, file: java.io.File, input: receptor.core.mcp.ViewInput): receptor.shell.ShownFile?
}

fun interface ToolAudit {
    val sessionPhotos: SessionPhotoViewer? get() = null

    suspend fun record(principal: Principal, tool: ToolName, detail: String, outcome: String)

    suspend fun recordBeforeRunning(principal: Principal, tool: ToolName, detail: String, outcome: String): ToolAdmission {
        record(principal, tool, detail, outcome)
        return ToolAdmission.Recorded
    }

    suspend fun callSummary(callId: String): CallSummary? = null

    suspend fun waiting(connectionId: String, callId: String? = null): String? = null
}
