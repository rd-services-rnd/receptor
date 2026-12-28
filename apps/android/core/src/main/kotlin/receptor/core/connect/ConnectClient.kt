package receptor.core.connect

import kotlinx.serialization.Serializable

@Serializable
enum class ConnectClient(
    val displayName: String,
    val steps: ClientSteps,
    val reconnectSteps: ReconnectSteps,
    val registeredNames: List<String>,
    val agentName: String = displayName,
) {
    CLAUDE(
        "Claude",
        ClientSteps.Walkthrough(
            beforeAddress = listOf(
                "In Claude, open Settings, then Connectors, then Add custom connector.",
                "Paste this address:",
            ),
            afterAddress = listOf("Choose Connect."),
        ),
        ReconnectSteps(
            steps = listOf(
                "In Claude, open Settings, then Connectors.",
                "Choose your Receptor connector, then Reconnect.",
            ),
            note = "On mobile, if you don't see Reconnect, open claude.ai in a browser.",
        ),
        registeredNames = listOf("Claude"),
    ),
    CHATGPT(
        "ChatGPT",
        ClientSteps.Walkthrough(
            beforeAddress = listOf(
                "In ChatGPT on the web, open Plugins, then choose + and Add custom MCP server.",
                "Name it, then paste this address:",
            ),
            afterAddress = listOf(
                "Choose OAuth, accept the warning, then choose Create as a plugin.",
                "Install the plugin.",
            ),
        ),
        ReconnectSteps(steps = listOf("In ChatGPT, open your Receptor plugin and sign in again when asked.")),
        registeredNames = listOf("ChatGPT", "OpenAI"),
    ),
    CLAUDE_CODE(
        "Claude Code",
        ClientSteps.Command("Run this in a terminal:", ClaudeCodeCommand::toAddServer, ClaudeCodeCommand.SIGN_IN_STEP),
        ReconnectSteps(steps = listOf(ClaudeCodeCommand.RECONNECT_STEP)),
        registeredNames = listOf("Claude Code"),
    ),
    OTHER(
        "An app that accepts an MCP address",
        ClientSteps.Address("Paste this address into your app."),
        ReconnectSteps(steps = listOf("Open the Receptor server in your app and sign in again.")),
        registeredNames = emptyList(),
        agentName = "your agent",
    ),
    ;

    fun toAskedName(connectionClientName: String): String = connectionClientName.ifBlank { agentName }

    companion object {
        private val WORD_BREAK = Regex("[^\\p{L}\\p{N}]+")

        fun fromClientName(clientName: String): ConnectClient {
            val words = toWords(clientName)
            return entries
                .flatMap { client -> client.registeredNames.map { client to toWords(it) } }
                .filter { (_, name) -> words.windowed(name.size).contains(name) }
                .maxByOrNull { (_, name) -> name.size }
                ?.first ?: OTHER
        }

        private fun toWords(name: String): List<String> = name.lowercase().split(WORD_BREAK).filter { it.isNotEmpty() }
    }
}
