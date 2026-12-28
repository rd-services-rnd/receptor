package receptor.core.audit

class CommandAuditText private constructor(val done: String?, val verb: String?) {
    companion object {
        fun build(done: String?, isFailure: Boolean, verb: () -> String): CommandAuditText =
            if (isFailure) CommandAuditText(null, verb()) else CommandAuditText(done, null)
    }
}
