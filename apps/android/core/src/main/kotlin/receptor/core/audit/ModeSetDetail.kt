package receptor.core.audit

data class ModeSetDetail(val agentName: String, val fromTitle: String, val toTitle: String) {
    fun toStored(): String = AgentAuditDetail(agentName, "$fromTitle$TO$toTitle").toStored()

    companion object {
        private const val TO = " to "

        fun find(detail: String): ModeSetDetail? {
            val agent = AgentAuditDetail.find(detail) ?: return null
            val titles = agent.subject.split(TO)
            if (titles.size != 2 || titles.any { it.isBlank() }) return null
            return ModeSetDetail(agent.agentName, titles[0], titles[1])
        }
    }
}
