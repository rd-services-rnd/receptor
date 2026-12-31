package receptor.core.connect

import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConnectClientTest {
    @Test fun theChooserListsClaudeChatGptClaudeCodeAndAnotherClientInThatOrder() {
        assertEquals(
            listOf("Claude", "ChatGPT", "Claude Code", "An app that accepts an MCP address"),
            ConnectClient.entries.map { it.displayName },
        )
    }

    @Test fun eachClientNeedsTheKindOfStepsItReallyHas() {
        val kinds: Map<ConnectClient, KClass<out ClientSteps>> = mapOf(
            ConnectClient.CLAUDE to ClientSteps.Walkthrough::class,
            ConnectClient.CHATGPT to ClientSteps.Walkthrough::class,
            ConnectClient.CLAUDE_CODE to ClientSteps.Command::class,
            ConnectClient.OTHER to ClientSteps.Address::class,
        )
        assertEquals(ConnectClient.entries.toSet(), kinds.keys)
        kinds.forEach { (client, kind) -> assertEquals(kind, client.steps::class, client.name) }
    }

    @Test fun theNamedClientsAreAskedByTheirOwnNameAndAnotherClientIsCalledYourAiApp() {
        assertEquals(
            listOf("Claude", "ChatGPT", "Claude Code", "your AI app"),
            ConnectClient.entries.map { it.agentName },
        )
    }

    @Test fun theNameOfTheClientThatConnectedIsAskedAndTheChosenAppOnlyStandsInWhenItHasNone() {
        assertEquals(
            List(ConnectClient.entries.size) { "Claude Desktop" },
            ConnectClient.entries.map { it.toAskedName("Claude Desktop") },
        )
        assertEquals(
            listOf("Claude", "ChatGPT", "Claude Code", "your AI app"),
            ConnectClient.entries.map { it.toAskedName("") },
        )
    }

    @Test fun claudeAddsACustomConnectorFromItsConnectorsPage() {
        val steps = ConnectClient.CLAUDE.steps as ClientSteps.Walkthrough
        assertEquals(
            listOf(
                "On your computer, open claude.ai/customize/connectors.", "Choose Add, then Add custom connector.", "Name it Receptor and enter the Receptor address.",
                "Check the address, then choose Continue and Add.", "Choose Connect, then match the number on this phone.",
            ),
            steps.steps + steps.finishOnComputer,
        )
    }

    @Test fun claudesLinkFillsInTheAddressOfThisPhone() {
        val link = (ConnectClient.CLAUDE.steps as ClientSteps.Walkthrough).link
        assertEquals("Open claude.ai", link.label)
        assertEquals(
            "https://claude.ai/customize/connectors?modal=add-custom-connector&connectorName=Receptor" +
                "&connectorUrl=https%3A%2F%2Fmcp.receptor.sh%2Fmcp",
            link.toUrl("https://mcp.receptor.sh/mcp"),
        )
        assertTrue(link.toUrl("https://a.example/mcp?x=1&modal=y").endsWith("&connectorUrl=https%3A%2F%2Fa.example%2Fmcp%3Fx%3D1%26modal%3Dy"))
    }

    @Test fun claudesReconnectLinkOpensItsConnectorsWithoutTheAddress() {
        val link = ConnectClient.CLAUDE.reconnectSteps.link!!
        assertEquals("https://claude.ai/customize/connectors", link.toUrl("https://mcp.receptor.sh/mcp"))
    }

    @Test fun chatGptAddsACustomMcpServerFromPlugins() {
        val steps = ConnectClient.CHATGPT.steps as ClientSteps.Walkthrough
        assertEquals(
            listOf(
                "In ChatGPT on the web, open Plugins, then choose + and Add custom MCP server.", "Name it Receptor, then paste this address:",
                "Choose OAuth. Read the warning and check the address before continuing.", "Choose Create as a plugin, then install it.",
            ),
            steps.steps,
        )
        assertEquals("Name it Receptor, then paste this address:", steps.steps[checkNotNull(steps.addressStep) - 1])
        assertEquals("On a Business plan, only an admin or owner can add Receptor.", steps.whoCanAdd)
        assertEquals("Open chatgpt.com", steps.link.label)
        assertEquals("https://chatgpt.com/", steps.link.toUrl("https://mcp.receptor.sh/mcp"))
    }

    @Test fun chatGptSaysWhoCanAddReceptorAndWhereToAskAndNoOtherAppDoes() {
        val chatGpt = ConnectClient.CHATGPT
        assertEquals("Plus, Pro, Business, Enterprise or Edu", chatGpt.planNote)
        assertEquals("If Receptor is missing, use ChatGPT on the web.", chatGpt.askLink?.note)
        val others = ConnectClient.entries - chatGpt
        assertTrue(others.all { it.planNote == null && it.askLink?.note == null })
    }

    @Test fun everyWalkthroughEndsByComingBackToReceptorWithTheNumber() {
        assertEquals(
            listOf("Check this address in Claude, then choose Connect. Come back with the number.", "Come back here when you see a number."),
            ConnectClient.entries.map { it.steps }.filterIsInstance<ClientSteps.Walkthrough>().map { it.finish },
        )
    }

    @Test fun theSignInIsOnAComputerOnlyWhenTheRouteSaysSo() {
        assertEquals(List(ConnectClient.entries.size) { SignInPlace.THIS_PHONE }, ConnectClient.entries.map { SignInPlace.find(it, isOnComputer = false) })
        assertEquals(
            listOf(SignInPlace.COMPUTER, SignInPlace.UNKNOWN, SignInPlace.UNKNOWN, SignInPlace.UNKNOWN),
            ConnectClient.entries.map { SignInPlace.find(it, isOnComputer = true) },
        )
    }

    @Test fun claudeCodeRunsTheAddCommandWithTheAddress() {
        val steps = ConnectClient.CLAUDE_CODE.steps as ClientSteps.Command
        assertEquals("Run this in a terminal:", steps.intro)
        assertEquals(
            "claude mcp add --transport http phone --scope user https://mcp.receptor.sh/mcp",
            steps.toCommand("https://mcp.receptor.sh/mcp"),
        )
    }

    @Test fun claudeCodeThenAsksForTheSignInThatTheCommandDoesNotDo() {
        val steps = ConnectClient.CLAUDE_CODE.steps as ClientSteps.Command
        assertEquals("Then open Claude Code, run /mcp and choose phone to sign in.", steps.signIn)
    }

    @Test fun theTailscalePageAsksForTheSameSignIn() {
        assertEquals("Then open Claude Code, run /mcp and choose phone to sign in.", ClaudeCodeCommand.SIGN_IN_STEP)
    }

    @Test fun theSignInStepNamesTheServerTheCommandAdds() {
        val steps = ConnectClient.CLAUDE_CODE.steps as ClientSteps.Command
        val addedName = steps.toCommand("https://mcp.receptor.sh/mcp").substringAfter("--transport http ").substringBefore(" ")
        assertEquals("phone", addedName)
        assertTrue(steps.signIn.contains("choose $addedName to sign in"), steps.signIn)
    }

    @Test fun theCommandForATailnetAddressNamesTheServerPhone() {
        assertEquals(
            "claude mcp add --transport http phone --scope user http://pixel.example.ts.net:8977/mcp",
            ClaudeCodeCommand.toAddServer("http://pixel.example.ts.net:8977/mcp"),
        )
    }

    @Test fun anotherClientAsksTheOwnerToPasteTheAddress() {
        val steps = ConnectClient.OTHER.steps as ClientSteps.Address
        assertEquals("Paste this address into your app.", steps.line)
    }


    @Test fun everyClientHasReconnectInstructionsForTheServerItAlreadyHas() {
        assertEquals(
            ReconnectSteps(
                steps = listOf(
                    "Choose your Receptor connector.",
                    "Choose Connect. If you don't see it, choose Disconnect, then Connect.",
                ),
                link = AppLink("Open Claude connectors", "https://claude.ai/customize/connectors"),
            ),
            ConnectClient.CLAUDE.reconnectSteps,
        )
        assertEquals(
            ReconnectSteps(steps = listOf("In ChatGPT, open your Receptor plugin and sign in again when asked.")),
            ConnectClient.CHATGPT.reconnectSteps,
        )
        assertEquals(
            ReconnectSteps(steps = listOf("In Claude Code, run /mcp and choose phone to sign in again.")),
            ConnectClient.CLAUDE_CODE.reconnectSteps,
        )
        assertEquals(
            listOf("In Garden helper, open connection settings, choose Receptor and sign in again."),
            ConnectClient.OTHER.reconnectSteps.toLines("Garden helper"),
        )
        ConnectClient.entries.forEach { client ->
            assertTrue(client.reconnectSteps.steps.all { it.isNotBlank() }, client.name)
            if (client != ConnectClient.CLAUDE) assertNull(client.reconnectSteps.link, client.name)
            if (client != ConnectClient.OTHER) assertEquals(client.reconnectSteps.steps, client.reconnectSteps.toLines("Garden helper"), client.name)
        }
    }

    @Test fun theClaudeCodeReconnectStepNamesTheServerTheCommandAdds() {
        val addedName = ClaudeCodeCommand.toAddServer("https://mcp.receptor.sh/mcp").substringAfter("--transport http ").substringBefore(" ")
        assertTrue(ClaudeCodeCommand.RECONNECT_STEP.contains("choose $addedName to sign in again"), ClaudeCodeCommand.RECONNECT_STEP)
    }

    @Test fun theNamesClaudeAndClaudeCodeRegisterWithFindTheirOwnApps() {
        assertEquals(ConnectClient.CLAUDE, ConnectClient.fromClientName("Claude"))
        assertEquals(ConnectClient.CLAUDE_CODE, ConnectClient.fromClientName("Claude Code"))
    }

    @Test fun claudeCodeWinsOverClaudeWhereverItsWordsAppear() {
        listOf("Claude Code", "Claude Code (phone)", "claude-code", "CLAUDE CODE", "Anthropic Claude Code").forEach {
            assertEquals(ConnectClient.CLAUDE_CODE, ConnectClient.fromClientName(it), it)
        }
    }

    @Test fun claudeIsFoundInTheOtherNamesItsAppsMaySend() {
        listOf("claude.ai", "Claude Desktop", "Claude for iOS", "https://claude.ai/oauth/mcp-oauth-client-metadata").forEach {
            assertEquals(ConnectClient.CLAUDE, ConnectClient.fromClientName(it), it)
        }
    }

    @Test fun chatGptIsFoundByItsOwnNameOrByOpenAi() {
        listOf("ChatGPT", "chatgpt", "OpenAI", "OpenAI ChatGPT", "ChatGPT Connectors", "https://chatgpt.com/connector").forEach {
            assertEquals(ConnectClient.CHATGPT, ConnectClient.fromClientName(it), it)
        }
    }

    @Test fun aNameWithNoKnownAppIsAnotherMcpClient() {
        listOf("", "MCP Inspector", "Cursor", "Claudette", "codeclaude", "client-7f3a").forEach {
            assertEquals(ConnectClient.OTHER, ConnectClient.fromClientName(it), it)
        }
    }

    @Test fun everyAppIsFoundFromItsOwnDisplayName() {
        ConnectClient.entries.forEach { assertEquals(it, ConnectClient.fromClientName(it.displayName), it.name) }
    }

    @Test fun theFirstQuestionOpensInTheChatAppsAndIsCopiedForTheRest() {
        assertEquals("https://claude.ai/new?q=Am+I+there%3F", ConnectClient.CLAUDE.askLink?.toUrl("Am I there?"))
        assertEquals("https://chatgpt.com/?q=Am+I+there%3F", ConnectClient.CHATGPT.askLink?.toUrl("Am I there?"))
        assertEquals(listOf(null, null), listOf(ConnectClient.CLAUDE_CODE, ConnectClient.OTHER).map { it.askLink })
    }

    @Test fun onlyClaudeIsAddedFromThisPhone() {
        assertEquals(listOf(ConnectClient.CLAUDE), ConnectClient.entries.filter { it.opensOnPhone })
    }
}
