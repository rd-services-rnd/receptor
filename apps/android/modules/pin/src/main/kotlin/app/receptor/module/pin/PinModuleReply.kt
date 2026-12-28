package app.receptor.module.pin

import receptor.core.FailureRecorder
import receptor.core.catchAndRecordFailure
import receptor.core.modules.ModuleProtocol
import receptor.core.modules.pin.PinCall
import receptor.core.modules.pin.PinRefusal
import receptor.core.modules.pin.PinReply
import receptor.core.modules.pin.PinRequest

internal class PinModuleReply(val status: Int, val json: String) {
    constructor(refusal: PinRefusal) : this(ModuleProtocol.REFUSED, refusal.encode())
}

internal fun <Q : PinRequest, A : PinReply> runPinModuleCall(
    call: PinCall<Q, A>,
    read: () -> String,
    perform: (Q) -> PinReply?,
    recordFailure: FailureRecorder,
): PinModuleReply {
    val args = recordFailure.catchAndRecordFailure("Invalid PIN module arguments") {
        call.parseRequest(read())
    }.getOrNull() ?: return PinModuleReply(PinRefusal.INVALID)
    val answer = recordFailure.catchAndRecordFailure("PIN module operation failed") {
        val result = perform(args) ?: return@catchAndRecordFailure null
        @Suppress("UNCHECKED_CAST")
        call.encodeReply(result as A)
    }.getOrElse { return PinModuleReply(PinRefusal.FAILED) } ?: return PinModuleReply(PinRefusal.NOT_FOUND)
    return PinModuleReply(ModuleProtocol.ACCEPTED, answer)
}
