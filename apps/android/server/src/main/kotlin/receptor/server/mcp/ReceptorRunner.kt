package receptor.server.mcp

import receptor.core.mcp.CallEnvironment
import receptor.core.mcp.Principal
import receptor.shell.ExecResult
import receptor.shell.ShellFolders

data class ReceptorRun(
    val folders: ShellFolders,
    val argv: List<String>,
    val stdin: String?,
    val environment: CallEnvironment,
    val principal: Principal,
    val timeoutMs: Long,
)

fun interface ReceptorRunner {
    suspend fun run(
        run: ReceptorRun,
        onTick: suspend (elapsedMs: Long) -> Unit,
        held: suspend () -> Boolean,
    ): ExecResult
}
