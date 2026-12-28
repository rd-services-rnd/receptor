package receptor.core.gateway

import receptor.core.files.DeviceTransfer

object DeviceSet {
    const val CONNECTION_REF = "connection_ref"
    const val SUPPORT = "x-receptor-device-sets"
    const val VERSION = "1"
    const val READ_ON = "x-receptor-read-on"
    const val READ_UNTRUSTED = "readUntrusted"
    val headers = setOf(GatewayApproval.HEADER, SUPPORT, READ_ON, DeviceTransfer.PROOF)

    sealed interface Call {
        data object Single : Call
        class Member(val source: Handle?, val proof: DeviceTransfer.Proof? = null) : Call
    }

    class Handle private constructor(val value: String) {
        companion object {
            private val pattern = Regex("[a-z0-9]+(-[a-z0-9]+)*")
            fun find(value: String): Handle? =
                if (value.length <= PhoneSocketHeaders.DEVICE_NAME_MAX_CHARS && value != "all" && pattern.matches(value)) Handle(value) else null
        }
    }
}
