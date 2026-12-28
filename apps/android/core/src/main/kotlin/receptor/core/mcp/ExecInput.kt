package receptor.core.mcp

import receptor.core.findText
import kotlinx.serialization.json.JsonObject

class ExecInput private constructor(
    val cmd: String,
    val timeoutSeconds: Int,
    val cwd: String?,
    val isBackground: Boolean,
) {
    companion object {
        const val DEFAULT_TIMEOUT_SECONDS = 120
        const val MAX_TIMEOUT_SECONDS = 3600

        fun parse(args: JsonObject): ExecInput {
            val cmd = args.findText("cmd")?.takeIf { it.isNotBlank() } ?: throw ToolInputException("cmd is required")
            return ExecInput(
                cmd,
                (args.int("timeout_s") ?: DEFAULT_TIMEOUT_SECONDS).coerceIn(1, MAX_TIMEOUT_SECONDS),
                args.findText("cwd"),
                args.bool("background") == true,
            )
        }
    }
}
