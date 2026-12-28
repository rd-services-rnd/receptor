package receptor.core.policy

object AgentStatus {
    const val COMMAND = "status"
    const val PAUSED_KEY = "paused"

    fun listFields(record: AgentRecord): List<Pair<String, String>> = listOf(
        ModeChoice.STATUS_KEY to record.view.key,
        CodeAccess.STATUS_KEY to record.settings.code.key,
        InternetAccess.STATUS_KEY to record.settings.internet.key,
    )
}
