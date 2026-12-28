package receptor.server.mcp

import receptor.core.audit.ExecAuditDetail
import receptor.core.auth.CallGrants
import receptor.core.mcp.ExecInput
import receptor.core.mcp.Principal
import receptor.core.mcp.jsonObjectOf

class ExecCall(val input: ExecInput, val principal: Principal, val callId: String) {
    val detail: String = jsonObjectOf(ExecAuditDetail.CALL to callId, ExecAuditDetail.COMMAND to input.cmd).toString()
    val grantLifetimeMs: Long = CallGrants.lifetimeMs(input.timeoutSeconds)
    val timeoutMs: Long = input.timeoutSeconds * 1000L
}
