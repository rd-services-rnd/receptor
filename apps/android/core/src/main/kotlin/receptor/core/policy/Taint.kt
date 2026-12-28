package receptor.core.policy

import receptor.core.gateway.DeviceSet

sealed interface Taint {
    fun buildWarning(clientName: String): String

    data class Read(val what: String, val atMs: Long) : Taint {
        override fun buildWarning(clientName: String) = "$clientName recently read $what"
    }

    data class OtherDevice(val source: DeviceSet.Handle) : Taint {
        override fun buildWarning(clientName: String) = "$clientName recently read other people's words on ${source.value}"
    }

    data object ViewedFile : Taint {
        override fun buildWarning(clientName: String) = "$clientName has just opened a file that may hold other people's words"
    }

    data object OwnProgram : Taint {
        override fun buildWarning(clientName: String) = "$clientName may have read other people's words with its own program"
    }

    data object RunningJob : Taint {
        override fun buildWarning(clientName: String) = "$clientName may be reading other people's words with a program it left running"
    }

    data object BeforeRestart : Taint {
        override fun buildWarning(clientName: String) = "$clientName may have read other people's words before Receptor restarted"
    }
}
