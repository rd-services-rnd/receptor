package receptor.core.audit

object AuditEntries {
    fun build(seq: Long, action: String, detail: String = "", actor: String = "conn-1", outcome: String = "ok") =
        AuditEntry(seq, 1_000L * seq, actor, action, detail, outcome, "", "")

    fun riskOn(seq: Long, detail: String) = build(seq, AuditAction.RISK_ON.key, detail, actor = "owner")

    fun riskOff(seq: Long, detail: String) = build(seq, AuditAction.RISK_OFF.key, detail, actor = "owner")

    fun cmd(seq: Long, line: String, actor: String = "conn-1") =
        build(seq, AuditAction.CMD.key, """{"line":${quoteJson(line)},"kind":"acted"}""", actor, "exit 0")

    fun exec(seq: Long, command: String) =
        build(seq, AuditAction.RUNTIME_EXEC.key, """{"call":"c$seq","cmd":${quoteJson(command)}}""", outcome = "exit 0")

    private fun quoteJson(text: String) = kotlinx.serialization.json.JsonPrimitive(text).toString()
}
