package receptor.core.modules.pin

import receptor.core.cli.CommandFailure
import receptor.core.modules.screen.ScreenRefusal

enum class PinRefusal(private val wire: ScreenRefusal, private val message: String) {
    INVALID(ScreenRefusal.INVALID, "PIN Unlock could not use those arguments."),
    NOT_FOUND(ScreenRefusal.NOT_FOUND, "PIN Unlock found no matching PIN or place."),
    FAILED(ScreenRefusal.FAILED, "PIN Unlock could not complete the request."),
    BUSY(ScreenRefusal.BUSY, "PIN Unlock is busy."),
    UNAVAILABLE(ScreenRefusal.UNAVAILABLE, "PIN Unlock is unavailable."),
    TIMEOUT(ScreenRefusal.TIMEOUT, "PIN Unlock ran out of time."),
    ;

    val key get() = wire.key

    fun toFailure() = CommandFailure(wire.exit, message, wire.reason)

    fun encode() = wire.encode()

    companion object {
        fun parse(json: String): PinRefusal {
            val wire = ScreenRefusal.parse(json)
            return entries.firstOrNull { it.wire == wire } ?: throw IllegalArgumentException("Unknown PIN module refusal")
        }
    }
}
