package receptor.core.connect

data class ReconnectSteps(
    val steps: List<String>,
    val link: AppLink? = null,
) {
    init {
        require(steps.isNotEmpty())
    }

    fun toLines(agentName: String): List<String> = steps.map { it.format(agentName) }
}
