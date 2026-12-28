package receptor.core.modules.screen

import receptor.core.Exit
import receptor.core.cli.CommandFailure
import receptor.core.cli.Reason
import receptor.core.modules.ModuleRefusal

enum class ScreenRefusal(val key: String, val exit: Int, val reason: Reason?, private val message: String) {
    INVALID("invalid", Exit.USAGE, null, "The Screen module could not use those arguments."),
    MOVED("moved", Exit.FAILED, Reason.FAILED, "The screen changed. Read it again before acting."),
    NOT_FOUND("not-found", Exit.FAILED, Reason.NOT_FOUND, "Nothing on screen matches."),
    AMBIGUOUS("ambiguous", Exit.FAILED, Reason.AMBIGUOUS, "More than one thing on screen matches."),
    FAILED("failed", Exit.FAILED, Reason.FAILED, "The Screen module could not complete the request."),
    BUSY("busy", Exit.RETRY_LATER, Reason.BUSY, "The Screen module is busy."),
    UNAVAILABLE("unavailable", Exit.UNAVAILABLE, Reason.UNAVAILABLE, "The Screen module is unavailable."),
    TIMEOUT("timeout", Exit.TIMEOUT, null, "The Screen module ran out of time."),
    ;

    fun toFailure() = CommandFailure(exit, message, reason)

    fun encode(): String = ModuleRefusal(key).encode()

    companion object {
        fun parse(json: String): ScreenRefusal {
            val key = ModuleRefusal.parse(json)
            return entries.firstOrNull { it.key == key } ?: throw IllegalArgumentException("Unknown module refusal")
        }
    }
}
