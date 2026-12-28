package receptor.core.modules.texts

import receptor.core.Exit
import receptor.core.cli.CommandFailure
import receptor.core.cli.Reason
import receptor.core.modules.ModuleRefusal

enum class TextsRefusal(val key: String, val exit: Int, private val reason: Reason?, private val message: String) {
    INVALID("invalid", Exit.USAGE, null, "The Texts module could not use those arguments."),
    FAILED("failed", Exit.FAILED, Reason.FAILED, "The Texts module could not complete the request."),
    BUSY("busy", Exit.RETRY_LATER, Reason.BUSY, "The Texts module is busy."),
    UNAVAILABLE("unavailable", Exit.UNAVAILABLE, Reason.UNAVAILABLE, "The Texts module is unavailable."),
    TIMEOUT("timeout", Exit.TIMEOUT, null, "The Texts module ran out of time."),
    ;

    fun toFailure() = CommandFailure(exit, message, reason)
    fun encode(): String = ModuleRefusal(key).encode()

    companion object {
        fun parse(json: String): TextsRefusal {
            val key = ModuleRefusal.parse(json)
            return entries.firstOrNull { it.key == key } ?: throw IllegalArgumentException("Unknown Texts refusal")
        }
    }
}
