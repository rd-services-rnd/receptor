package receptor.core.policy

data class AgentPlan(
    val before: AgentRecord,
    val after: AgentRecord,
    val needsFingerprint: Boolean,
) {
    val isChange: Boolean get() = after != before

    val stopsCode: Boolean get() = before.settings.code.runsCode && !after.settings.code.runsCode

    companion object {
        fun build(before: AgentRecord, after: AgentRecord): AgentPlan =
            AgentPlan(before, after, needsFingerprint = after.settings.isWiderSomewhereThan(before.settings))
    }
}
