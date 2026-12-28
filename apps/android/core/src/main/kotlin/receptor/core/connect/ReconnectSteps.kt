package receptor.core.connect

data class ReconnectSteps(
    val steps: List<String>,
    val note: String? = null,
) {
    init {
        require(steps.isNotEmpty())
    }
}
