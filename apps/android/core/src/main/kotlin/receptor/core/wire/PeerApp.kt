package receptor.core.wire

import receptor.core.sandbox.SandboxSlot

sealed interface PeerApp {
    val packageName: String

    data object Front : PeerApp {
        override val packageName = Wire.FRONT_SHELL_PACKAGE
    }

    data class Sandbox(val slot: SandboxSlot) : PeerApp {
        override val packageName get() = slot.packageName
    }

    companion object {
        fun find(packageName: String): PeerApp? = when (packageName) {
            Wire.FRONT_SHELL_PACKAGE -> Front
            else -> SandboxSlot.findByPackage(packageName)?.let(::Sandbox)
        }
    }
}
