package receptor.core.connect

object ClaudeCodeCommand {
    private const val SERVER_NAME = "phone"
    private const val ADD_SERVER = "claude mcp add --transport http $SERVER_NAME --scope user"

    const val SIGN_IN_STEP = "Then open Claude Code, run /mcp and choose $SERVER_NAME to sign in."
    const val RECONNECT_STEP = "In Claude Code, run /mcp and choose $SERVER_NAME to sign in again."

    fun toAddServer(address: String): String = "$ADD_SERVER $address"
}
