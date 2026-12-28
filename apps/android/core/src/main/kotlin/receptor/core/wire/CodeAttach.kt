package receptor.core.wire

import receptor.core.modules.ModuleProtocol

object CodeAttach {
    const val DESCRIPTOR = Wire.ATTACH_DESCRIPTOR
    const val OPEN_COMMAND_CODE = 4
    const val ACCEPTED = Wire.ATTACH_ACCEPTED
    const val REFUSED = Wire.ATTACH_REFUSED
    const val TIMEOUT_MS = ModuleProtocol.CALL_TIMEOUT_MS
}
