package app.receptor.broker.activity

import receptor.core.policy.ConfirmRequest

object ReceptorAudit {
    fun requestDetail(r: ConfirmRequest, title: String, requestId: String? = null, act: String? = null) =
        receptor.core.mcp.jsonObjectOf("connection" to r.connectionId, "title" to title, "cmd" to receptor.core.audit.ExecAuditDetail.forActivityFromCommandLine(r.action), "kind" to r.kind.name.lowercase(),
            "call" to r.callId.ifEmpty { null }, "request" to requestId, "act" to act).toString()
}
