package receptor.core.connect

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import receptor.core.auth.SignInPath

private const val CHOOSE = "choose"
private const val MANAGE = "manage_address"

@Serializable
sealed interface ConnectStep {
    @Serializable @SerialName(CHOOSE)
    data object Choose : ConnectStep

    @Serializable @SerialName("other_ways")
    data object OtherWays : ConnectStep

    @Serializable @SerialName("local_address")
    data object LocalAddress : ConnectStep

    @Serializable @SerialName("set_up_address")
    data class SetUpAddress(val client: ConnectClient, val isReconnect: Boolean = false) : ConnectStep

    @Serializable @SerialName(MANAGE)
    data object ManageAddress : ConnectStep

    @Serializable @SerialName("add_client")
    data class AddClient(val client: ConnectClient, val isReconnect: Boolean = false, val isOnComputer: Boolean = false) : ConnectStep {
        fun toTryAgain(turnedDownName: String): AddClient {
            val turnedDown = ConnectClient.fromClientName(turnedDownName).takeIf { it != ConnectClient.OTHER }
            return copy(client = turnedDown ?: client, isReconnect = true)
        }
    }

    @Serializable @SerialName("choose_gateway_client")
    data object GatewayClient : ConnectStep

    @Serializable @SerialName("web_address")
    data object WebAddress : ConnectStep

    @Serializable @SerialName("tailscale")
    data object Tailscale : ConnectStep

    fun toSignInReturn(): String = when (this) {
        Choose -> CHOOSE
        ManageAddress -> MANAGE
        is SetUpAddress -> "${client.name}:$isReconnect"
        else -> error("Invalid sign-in destination")
    }

    companion object {
        fun parseSignInReturn(raw: String?, recordFailure: receptor.core.FailureRecorder): ConnectStep? = when (raw) {
            null -> null
            CHOOSE -> Choose
            MANAGE -> ManageAddress
            else -> {
                val client = ConnectClient.entries.find { it.name == raw.substringBefore(':') }
                val reconnect = raw.substringAfter(':', "").toBooleanStrictOrNull()
                if (client != null && reconnect != null) SetUpAddress(client, reconnect)
                else {
                    recordFailure("Invalid sign-in destination")
                    null
                }
            }
        }
    }

    val isSignInDestination: Boolean get() = this == Choose || isAddressStep

    val isAddressStep: Boolean get() = this is SetUpAddress || this is ManageAddress

    val isClientStep: Boolean get() = this is SetUpAddress || this is AddClient

    fun isAwaitingSignInFrom(path: SignInPath): Boolean = when (this) {
        is AddClient -> path == SignInPath.ReceptorAddress
        WebAddress -> path == SignInPath.WebAddress
        Tailscale -> path is SignInPath.Tailnet
        LocalAddress -> path == SignInPath.ThisPhone
        Choose, OtherWays, GatewayClient, ManageAddress, is SetUpAddress -> false
    }

    val shouldHoldPairingWindow: Boolean get() = isClientStep || this == WebAddress || this == Tailscale || this == LocalAddress
}
