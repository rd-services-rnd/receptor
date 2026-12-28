package receptor.server.mcp

data class CallSummary(val steps: List<Step>, val asked: Int, val owner: String) {
    data class Step(val ok: Boolean, val command: String, val reason: String? = null)

    fun failureLine(): String? {
        if (steps.size <= 1) return null
        val failed = steps.indexOfFirst { !it.ok }
        if (failed < 0) return null
        val after = steps.size - failed - 1
        return buildString {
            append("[receptor: ")
            if (failed > 0) append("$failed step${if (failed == 1) "" else "s"} ok; ")
            append("step ${failed + 1} failed: ").append(steps[failed].command.removePrefix("receptor "))
            steps[failed].reason?.let { append(" (").append(it).append(')') }
            append(if (after == 0) "; nothing ran after it]" else "; $after more ran after it]")
        }
    }

    fun batchHint(): String? = if (asked >= 2)
        "[receptor: this call asked $owner $asked times. Several in one job? Use receptor batch and they are asked once.]" else null
}
