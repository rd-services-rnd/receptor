package receptor.server.hosted

data class HostedSettings(
    val hostedKind: String,
    val gatewayUrl: String,
    val control: String,
    val gatewaySignIn: String,
)
