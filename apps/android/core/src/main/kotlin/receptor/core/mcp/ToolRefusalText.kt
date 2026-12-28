package receptor.core.mcp

import receptor.core.cli.CommandFailure

object ToolRefusalText {
    fun build(failure: CommandFailure): String = buildString {
        append("receptor: ")
        failure.reason?.let { append(it).append(": ") }
        append(failure.message).append('\n')
        failure.hint?.let { append("hint: ").append(it).append('\n') }
    }
}
