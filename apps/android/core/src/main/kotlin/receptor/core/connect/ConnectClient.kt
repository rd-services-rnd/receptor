package receptor.core.connect

import kotlinx.serialization.Serializable

@Serializable
enum class ConnectClient(
    val displayName: String,
    val steps: ClientSteps,
    val reconnectSteps: ReconnectSteps,
    val registeredNames: List<String>,
    val agentName: String = displayName,
    val askLink: AppLink? = null,
    val planNote: String? = null,
) {
    CLAUDE(
        "Claude",
        ClientSteps.Walkthrough(
            beforeAddress = listOf(
                "Open claude.ai/customize/connectors.",
                "Choose Add, then Add custom connector, and paste this address:",
            ),
            afterAddress = listOf("Choose Continue, then Add."),
            link = AppLink(
                "Add custom connector",
                "https://claude.ai/customize/connectors?modal=add-custom-connector&connectorName=Receptor",
                parameter = "connectorUrl",
                note = "Claude asks you to check the address first.",
            ),
        ),
        ReconnectSteps(
            steps = listOf(
                "Choose your Receptor connector.",
                "Choose Connect. If you don't see it, choose Disconnect first.",
            ),
            link = AppLink("Open Claude connectors", "https://claude.ai/customize/connectors"),
        ),
        registeredNames = listOf("Claude"),
        askLink = AppLink("Ask in Claude", "https://claude.ai/new", parameter = "q"),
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
            intro = "You add Receptor on ChatGPT's website. On a Business plan, only an admin or owner can do it.",
        ),
        ReconnectSteps(steps = listOf("In ChatGPT, open your Receptor plugin and sign in again when asked.")),
        registeredNames = listOf("ChatGPT", "OpenAI"),
        askLink = AppLink(
            "Ask in ChatGPT",
            "https://chatgpt.com/",
            parameter = "q",
            note = "Ask in ChatGPT, on its website if the app doesn't offer Receptor.",
        ),
        planNote = "Needs a ChatGPT Business, Enterprise or Edu plan.",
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

    val opensOnPhone: Boolean get() = (steps as? ClientSteps.Walkthrough)?.link != null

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
