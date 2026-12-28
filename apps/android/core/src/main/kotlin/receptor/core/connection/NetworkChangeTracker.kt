package receptor.core.connection

enum class NetworkSignal {
    NONE,
    RETRY,
    RECONNECT,
}

class NetworkChangeTracker {
    private var hasSeenNetwork = false
    private var currentHandle: Long? = null
    private var isValidated = false

    @Synchronized
    fun onAvailable(handle: Long): NetworkSignal {
        if (currentHandle == handle) return NetworkSignal.NONE
        val signal = if (hasSeenNetwork) NetworkSignal.RECONNECT else NetworkSignal.RETRY
        hasSeenNetwork = true
        currentHandle = handle
        isValidated = false
        return signal
    }

    @Synchronized
    fun onCapabilitiesChanged(handle: Long, isNowValidated: Boolean): NetworkSignal {
        if (currentHandle != handle) {
            val signal = when {
                hasSeenNetwork -> NetworkSignal.RECONNECT
                isNowValidated -> NetworkSignal.RETRY
                else -> NetworkSignal.NONE
            }
            hasSeenNetwork = true
            currentHandle = handle
            isValidated = isNowValidated
            return signal
        }
        val becameValidated = !isValidated && isNowValidated
        isValidated = isNowValidated
        return if (becameValidated) NetworkSignal.RETRY else NetworkSignal.NONE
    }

    @Synchronized
    fun onLost(handle: Long): NetworkSignal {
        hasSeenNetwork = true
        if (currentHandle == handle) {
            currentHandle = null
            isValidated = false
        }
        return NetworkSignal.NONE
    }
}
