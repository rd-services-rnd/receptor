package receptor.core.sandbox

import receptor.core.mcp.ExecInput

data class SandboxLaunch(
    val cmd: String,
    val cwd: String?,
    val timeoutMs: Long,
    val background: Boolean,
    val variables: Map<String, String>,
    val usesEgressProxy: Boolean,
) {
    init {
        requireRunnable(cmd, timeoutMs)
    }

    companion object {
        fun requireRunnable(cmd: String, timeoutMs: Long) {
            require(cmd.isNotEmpty()) { "a run needs a command" }
            require(timeoutMs in 1..MAX_TIMEOUT_MS) { "a run's time limit is out of range" }
        }

        const val MAX_TIMEOUT_MS = ExecInput.MAX_TIMEOUT_SECONDS * 1000L
    }
}
