package receptor.core.auth

import kotlinx.serialization.Serializable
import receptor.core.http.isLoopbackHost
import receptor.core.http.isTailnetAddress

@Serializable
sealed interface SignInPath {
    @Serializable data object WebAddress : SignInPath
    @Serializable data object ThisPhone : SignInPath
    @Serializable data object ReceptorAddress : SignInPath
    @Serializable data class Tailnet(val peer: String) : SignInPath
    @Serializable data object Unknown : SignInPath

    companion object {
        fun build(source: SignInSource): SignInPath {
            if (source == SignInSource.PUBLIC) return WebAddress
            if (source == SignInSource.GATEWAY) return ReceptorAddress
            val peer = source.findPeer() ?: return Unknown
            return when {
                isLoopbackHost(peer) -> ThisPhone
                isTailnetAddress(peer) -> Tailnet(peer)
                else -> Unknown
            }
        }
    }
}
