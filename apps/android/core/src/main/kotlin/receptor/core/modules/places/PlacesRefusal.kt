package receptor.core.modules.places

import receptor.core.Exit
import receptor.core.cli.CommandFailure
import receptor.core.cli.Reason
import receptor.core.modules.ModuleRefusal

enum class PlacesRefusal(val key: String, val exit: Int, private val reason: Reason?, private val message: String) {
    INVALID("invalid", Exit.USAGE, null, "The Places module could not use those arguments."),
    FAILED("failed", Exit.FAILED, Reason.FAILED, "The Places module could not complete the request."),
    BUSY("busy", Exit.RETRY_LATER, Reason.BUSY, "The Places module is busy."),
    UNAVAILABLE("unavailable", Exit.UNAVAILABLE, Reason.UNAVAILABLE, "The Places module is unavailable."),
    TIMEOUT("timeout", Exit.TIMEOUT, null, "The Places module ran out of time."),
    ;

    fun toFailure() = CommandFailure(exit, message, reason)
    fun encode(): String = ModuleRefusal(key).encode()

    companion object {
        fun parse(json: String): PlacesRefusal {
            val key = ModuleRefusal.parse(json)
            return entries.firstOrNull { it.key == key } ?: throw IllegalArgumentException("Unknown Places refusal")
        }
    }
}
