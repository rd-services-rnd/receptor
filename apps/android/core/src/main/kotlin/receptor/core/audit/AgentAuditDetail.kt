package receptor.core.audit

data class AgentAuditDetail(val agentName: String, val subject: String) {
    fun toStored(): String = "$agentName$SEPARATOR$subject"

    companion object {
        private const val SEPARATOR = ": "

        fun isAgentDetail(detail: String): Boolean = SEPARATOR in detail

        fun find(detail: String): AgentAuditDetail? {
            val parts = detail.split(SEPARATOR)
            if (parts.size != 2 || parts.any { it.isBlank() }) return null
            return AgentAuditDetail(parts[0], parts[1])
        }
    }
}
