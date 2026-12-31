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
    val appHost: String? = null,
) {
    CLAUDE(
        "Claude",
        ClientSteps.Walkthrough(
            steps = listOf(
                "On your computer, open claude.ai/customize/connectors.",
                "Choose Add, then Add custom connector.",
                "Name it Receptor and enter the Receptor address.",
                "Check the address, then choose Continue and Add.",
            ),
            finish = "Check this address in Claude, then choose Connect. Come back with the number.",
            link = AppLink(
                "Open claude.ai",
                "https://claude.ai/customize/connectors?modal=add-custom-connector&connectorName=Receptor",
                parameter = "connectorUrl",
            ),
            finishOnComputer = "Choose Connect, then match the number on this phone.",
        ),
        ReconnectSteps(
            steps = listOf(
                "Choose your Receptor connector.",
                "Choose Connect. If you don't see it, choose Disconnect, then Connect.",
            ),
            link = AppLink("Open Claude connectors", "https://claude.ai/customize/connectors"),
        ),
        registeredNames = listOf("Claude"),
        askLink = AppLink("Ask in Claude", "https://claude.ai/new", parameter = "q"),
        appHost = "claude.ai",
    ),
    CHATGPT(
        "ChatGPT",
        ClientSteps.Walkthrough(
            steps = listOf(
                "In ChatGPT on the web, open Plugins, then choose + and Add custom MCP server.",
                "Name it Receptor, then paste this address:",
                "Choose OAuth. Read the warning and check the address before continuing.",
                "Choose Create as a plugin, then install it.",
            ),
            finish = "Come back here when you see a number.",
            link = AppLink("Open chatgpt.com", "https://chatgpt.com/"),
            addressStep = 2,
            whoCanAdd = "On a Business plan, only an admin or owner can add Receptor.",
        ),
        ReconnectSteps(steps = listOf("In ChatGPT, open your Receptor plugin and sign in again when asked.")),
        registeredNames = listOf("ChatGPT", "OpenAI"),
        askLink = AppLink(
            "Ask in ChatGPT",
            "https://chatgpt.com/",
            parameter = "q",
            note = "If Receptor is missing, use ChatGPT on the web.",
        ),
        planNote = "Plus, Pro, Business, Enterprise or Edu",
        appHost = "chatgpt.com",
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
        ReconnectSteps(steps = listOf("In %s, open connection settings, choose Receptor and sign in again.")),
        registeredNames = emptyList(),
        agentName = "your AI app",
    ),
    ;

    val appLink: AppLink? get() = (steps as? ClientSteps.Walkthrough)?.link

    val opensOnPhone: Boolean get() = (steps as? ClientSteps.Walkthrough)?.opensOnPhone == true

    fun toAskedName(connectionClientName: String): String = connectionClientName.ifBlank { agentName }

    fun isNamed(clientName: String): Boolean = this == OTHER || this == fromClientName(clientName)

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
