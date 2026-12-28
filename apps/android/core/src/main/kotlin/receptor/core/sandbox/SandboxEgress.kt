package receptor.core.sandbox

object SandboxEgress {
    const val CALLBACK_DESCRIPTOR = "app.receptor.IEgressCallback"
    const val PASS_SOCKET_CODE = 1
    const val MAX_CONNECTIONS_PER_SLOT = 64
    const val SOCKET_DIR_NAME = ".receptor"
    const val SOCKET_FILE_NAME = "net.sock"
    const val SOCKET_RELATIVE_PATH = "$SOCKET_DIR_NAME/$SOCKET_FILE_NAME"
    const val ALL_PROXY_VAR = "ALL_PROXY"

    fun buildAllProxyValue(socketPath: String): String {
        require(socketPath.startsWith("/")) { "egress socket path must be absolute" }
        return "socks5h://localhost$socketPath"
    }
}
