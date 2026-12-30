package app.receptor.broker.ui.screens

import app.receptor.broker.approval.Approvals
import app.receptor.broker.R
import app.receptor.broker.StringsXml
import receptor.core.auth.Connection
import receptor.core.auth.SignInTitle
import receptor.core.connect.ConnectClient
import receptor.core.connect.SignInWait
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import app.receptor.broker.ui.screens.connect.toTryItLine
import app.receptor.broker.ui.screens.connect.findWaitingHint
import app.receptor.broker.ui.screens.connect.toWaitingLine

class ConnectTextTest {
    private val tryItTemplate = StringsXml.getText(R.string.connect_try_it)

    private fun connection(clientName: String) = Connection(
        id = "c1",
        clientId = "client-1",
        clientName = clientName,
        redirectUri = "https://client.example/callback",
        grant = "grant-1",
        createdAt = 0,
        lastUsedAt = 0,
    )

    @Test fun theTryItLineNamesTheClientThatConnectedWhateverAppWasChosen() {
        assertEquals(
            List(ConnectClient.entries.size) { "Try asking MCP Inspector" },
            ConnectClient.entries.map { toTryItLine(tryItTemplate, connection("MCP Inspector"), it) },
        )
    }

    @Test fun theTryItLineNamesTheChosenAppWhenTheConnectionHasNoClientName() {
        assertEquals(
            listOf("Try asking Claude", "Try asking ChatGPT", "Try asking Claude Code", "Try asking your agent"),
            ConnectClient.entries.map { toTryItLine(tryItTemplate, connection(""), it) },
        )
    }

    @Test fun theSamplePromptNamesNoClient() {
        assertEquals("What can you do on my phone?", StringsXml.getText(R.string.connect_sample_prompt))
    }

    @Test fun onlyNamedAppsAppearInTheWaitingLine() {
        val template = StringsXml.getText(R.string.connect_waiting)
        val generic = StringsXml.getText(R.string.connect_waiting_generic)
        assertEquals(
            listOf(
                "Waiting for Claude to sign in",
                "Waiting for ChatGPT to sign in",
                "Waiting for Claude Code to sign in",
                "Waiting for sign-in",
            ),
            ConnectClient.entries.map { toWaitingLine(template, generic, it) },
        )
    }

    @Test fun theWaitingHintSaysWhereToGoNext() {
        fun hints(hasLeft: Boolean) = ConnectClient.entries.map { client ->
            findWaitingHint(client, asksToKeepOpen = client != ConnectClient.OTHER, hasLeft)?.let { StringsXml.getText(it).format(client.agentName) }
        }
        assertEquals(
            listOf("Keep Receptor open on this phone.", "Keep Receptor open on this phone.", "Keep Receptor open on this phone.", null),
            hints(hasLeft = false),
        )
        assertEquals(
            listOf("Still waiting? Open Claude again.", "Still waiting? Open ChatGPT again.", "Keep Receptor open on this phone.", null),
            hints(hasLeft = true),
        )
    }

    @Test fun aPageThatCanOpenTheAppAgainDoesNotAlsoSaySo() {
        assertNull(findWaitingHint(ConnectClient.CHATGPT, asksToKeepOpen = true, hasLeft = true, hasOpenButton = true))
        assertEquals("Open ChatGPT again", StringsXml.getText(R.string.connect_open_again).format("ChatGPT"))
    }

    @Test fun theComputerStepsLeadBackToThisPhone() {
        assertEquals("I'm using a computer", StringsXml.getText(R.string.connect_use_computer))
        assertEquals("Use this phone instead", StringsXml.getText(R.string.connect_use_phone))
    }

    @Test fun aWaitThatCannotEndSaysWhy() {
        assertEquals("Receptor is paused, so agents can't sign in.", StringsXml.getText(R.string.connect_waiting_paused))
        assertEquals("Receptor has stopped, so agents can't sign in.", StringsXml.getText(R.string.connect_waiting_stopped))
    }

    @Test fun theTailscalePageNumbersItsFirstStepAsTheCommandToRun() {
        assertEquals("Run this on a computer in your Tailscale network:", StringsXml.getText(R.string.connect_tailscale_run))
    }

    @Test fun connectOffersAnAddressBeforeTheAlternatives() {
        assertEquals("Get a Receptor address", StringsXml.getText(R.string.connect_get_address))
        assertEquals("Sign in or sign up", StringsXml.getText(R.string.connect_gateway_sign_in))
        assertEquals("Other ways to connect", StringsXml.getText(R.string.connect_other_ways))
        assertTrue("connect_local_address" !in StringsXml.texts)
    }

    @Test fun eachOtherWaySaysWhoItIsFor() {
        assertEquals(
            "These options work without a Receptor account.",
            StringsXml.getText(R.string.connect_other_ways_lead),
        )
        assertEquals("For Claude Code on a computer that uses Tailscale", StringsXml.getText(R.string.connect_tailscale_for))
        assertEquals("For a web address that already leads to this phone", StringsXml.getText(R.string.web_for))
        assertEquals("For a setup link or code from your server", StringsXml.getText(R.string.relay_for))
        assertEquals("Use a terminal app on this phone", StringsXml.getText(R.string.connect_terminal_open))
    }

    @Test fun linkingAgainNeedsABrowserAndNotAComputer() {
        assertEquals("In a browser, sign in at %1\$s, then enter a code from here.", StringsXml.getText(R.string.connect_gateway_link_steps))
    }

    @Test fun theTerminalPageSaysWhichAppsCannotUseIt() {
        assertEquals("Terminal app on this phone", StringsXml.getText(R.string.connect_terminal_title))
        assertEquals("For an app such as Termux.", StringsXml.getText(R.string.connect_terminal_line))
        assertEquals("The Claude and ChatGPT apps can't use this address.", StringsXml.getText(R.string.connect_terminal_not_for_line))
        assertEquals("Already added? Sign in again from your app.", StringsXml.getText(R.string.connect_sign_in_again))
    }

    @Test fun theAddressFooterKeepsWhoCanReadRequestsAndRepliesBehindLearnMore() {
        assertEquals(
            "Your AI app uses this address to reach your phone. Requests pass through Receptor’s servers.",
            StringsXml.getText(R.string.connect_gateway_passes_through),
        )
        assertEquals(
            "Receptor and Cloudflare could read requests and replies. We keep only usage counts to apply limits. " +
                "We could act as an agent you've connected, within what you allowed it. " +
                "Only this phone can connect an agent, give one more access or lift a pause. " +
                "With Tailscale, nothing passes through us.",
            StringsXml.getText(R.string.connect_gateway_learn_more),
        )
    }

    @Test fun thePendingSignInBannerNamesTheAgentAndOffersReview() {
        val outbound = Approvals.Request("o1", Approvals.Kind.OUTBOUND, "c1", "Other", "Send?", null, null, "", null, null, 1_000L)
        val signIn = Approvals.Request("s1", Approvals.Kind.SIGN_IN, "", "Claude", SignInTitle.build("Claude"), null, null, "", null, null, 1_000L)
        val picked = SignInWait.findPending(listOf(outbound, signIn)) { it.kind == Approvals.Kind.SIGN_IN }
        assertEquals(signIn, picked)
        assertEquals("Claude is waiting for you", StringsXml.getText(R.string.home_request_waiting).format(picked!!.who))
        assertEquals("Connect Claude to this phone", picked.act)
        assertEquals("Review", StringsXml.getText(R.string.common_review))
    }

    @Test fun theReconnectAndTailscaleDiscoverabilityCopyIsShortAndPlain() {
        assertEquals("Add Receptor for the first time", StringsXml.getText(R.string.connect_first_time))
        assertEquals("I've already added Receptor", StringsXml.getText(R.string.connect_already_added))
        assertEquals("Need the address?", StringsXml.getText(R.string.connect_need_address))
        assertTrue("connect_tailscale_instead" !in StringsXml.texts)
    }
}
