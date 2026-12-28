package receptor.core.connect

sealed interface AddressAction {
    data class Next(val client: ConnectClient, val isReconnect: Boolean) : AddressAction

    data object ConnectAnAgent : AddressAction

    data object None : AddressAction
}
