package receptor.core.wire

import receptor.core.sandbox.SandboxSlot

sealed interface CallTarget {
    val execMode: ExecMode

    data object Receptor : CallTarget {
        override val execMode = ExecMode.RECEPTOR
    }

    data class Sandbox(val slot: SandboxSlot) : CallTarget {
        override val execMode = ExecMode.SHELL
    }
}
