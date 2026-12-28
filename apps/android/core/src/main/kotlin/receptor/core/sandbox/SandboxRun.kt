package receptor.core.sandbox

import receptor.core.mcp.CallEnvironment

data class SandboxRun(
    val cmd: String,
    val cwd: String? = null,
    val timeoutMs: Long,
    val background: Boolean = false,
    val call: CallEnvironment,
    val trigger: SandboxTrigger? = null,
)
