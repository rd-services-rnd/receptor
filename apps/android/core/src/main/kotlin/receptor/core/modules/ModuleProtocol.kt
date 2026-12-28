package receptor.core.modules

object ModuleProtocol {
    const val DISCOVERY_ACTION = "app.receptor.action.MODULE"
    const val BIND_PERMISSION = "app.receptor.permission.BIND_MODULE"
    const val DECLARATION_METADATA = "receptor.module"
    const val CALLBACK_DESCRIPTOR = "app.receptor.IModuleCallback"
    const val ACCEPTED = 1
    const val REFUSED = 0
    const val BIND_TIMEOUT_MS = 10_000L
    const val CALL_TIMEOUT_MS = 5_000L
    const val REQUEST_MAX_BYTES = 65_536
    const val REPLY_MAX_BYTES = 131_072
    const val EVENT_MAX_BYTES = 16_384
    const val EVENT_MAX_PER_SECOND = 10

    fun isSynchronous(flags: Int): Boolean = !isOneWay(flags)

    fun isOneWay(flags: Int): Boolean = flags and ONE_WAY != 0

    private const val ONE_WAY = 1
}
