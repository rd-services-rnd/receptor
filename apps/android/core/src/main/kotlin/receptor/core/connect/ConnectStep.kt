package receptor.core.connect

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import receptor.core.auth.SignInPath

@Serializable
sealed interface ConnectStep {
    @Serializable @SerialName("other_ways")
    data object OtherWays : ConnectStep

    @Serializable @SerialName("local_address")
    data object LocalAddress : ConnectStep

    @Serializable @SerialName("manage_address")
    data object ManageAddress : ConnectStep

    @Serializable @SerialName("add_client")
    data class AddClient(
        val client: ConnectClient,
        val isReconnect: Boolean = false,
        val isOnComputer: Boolean = false,
        val saysAdded: Boolean = false,
    ) : ConnectStep {
        fun toTryAgain(turnedDownName: String): AddClient {
            val turnedDown = ConnectClient.fromClientName(turnedDownName).takeIf { it != ConnectClient.OTHER }
            return copy(client = turnedDown ?: client, isReconnect = true)
        }
    }

    @Serializable @SerialName("web_address")
    data object WebAddress : ConnectStep

    @Serializable @SerialName("tailscale")
    data object Tailscale : ConnectStep

    fun isAwaitingSignInFrom(path: SignInPath): Boolean = when (this) {
        is AddClient -> path == SignInPath.ReceptorAddress
        WebAddress -> path == SignInPath.WebAddress
        Tailscale -> path is SignInPath.Tailnet
        LocalAddress -> path == SignInPath.ThisPhone
        OtherWays, ManageAddress -> false
    }

    val shouldHoldPairingWindow: Boolean get() = this != OtherWays && this != ManageAddress

    companion object {
        fun findReconnect(path: SignInPath): ConnectStep? = when (path) {
            SignInPath.WebAddress -> WebAddress
            is SignInPath.Tailnet -> Tailscale
            SignInPath.ThisPhone -> LocalAddress
            SignInPath.ReceptorAddress, SignInPath.Unknown -> null
        }
    }
}
