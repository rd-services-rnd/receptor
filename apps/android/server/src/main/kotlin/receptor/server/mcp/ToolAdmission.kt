package receptor.server.mcp

import receptor.core.mcp.ToolResult

sealed interface ToolAdmission {
    data object Recorded : ToolAdmission

    data object NotRecorded : ToolAdmission

    data class Refused(val text: String) : ToolAdmission {
        fun toResult(): ToolResult = ToolResult.text(text, isError = true)
    }
}
