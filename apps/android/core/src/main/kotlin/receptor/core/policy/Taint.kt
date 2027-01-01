package receptor.core.policy

import receptor.core.gateway.DeviceSet

sealed interface Taint {
    fun buildWarning(clientName: String): String

    data class Read(val what: String, val atMs: Long) : Taint {
        override fun buildWarning(clientName: String) = "$clientName recently read $what"
    }

    data class OtherDevice(val source: DeviceSet.Handle) : Taint {
        override fun buildWarning(clientName: String) = "$clientName recently read content from others on ${source.value}"
    }

    data object ViewedFile : Taint {
        override fun buildWarning(clientName: String) = "$clientName has just opened a file that may hold content from others"
    }

    data object OwnProgram : Taint {
        override fun buildWarning(clientName: String) = "$clientName may have read content from others with its own program"
    }

    data object RunningJob : Taint {
        override fun buildWarning(clientName: String) = "$clientName may be reading content from others with a program it left running"
    }

    data object BeforeRestart : Taint {
        override fun buildWarning(clientName: String) = "$clientName may have read content from others before Receptor restarted"
    }
}
