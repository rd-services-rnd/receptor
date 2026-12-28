package receptor.server.hosted

sealed interface GatewayFrame {
    data class Text(val text: String) : GatewayFrame

    class Binary(val bytes: ByteArray) : GatewayFrame
}
