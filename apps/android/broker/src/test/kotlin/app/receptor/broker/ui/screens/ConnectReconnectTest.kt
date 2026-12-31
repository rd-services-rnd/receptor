package app.receptor.broker.ui.screens

import app.receptor.broker.R
import app.receptor.broker.StringsXml
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.Route
import app.receptor.uikit.page.Tone
import receptor.core.auth.Connection
import receptor.core.auth.ConnectionKind
import receptor.core.auth.SignInPath
import receptor.core.connect.ConnectClient
import receptor.core.connect.ConnectStep
import receptor.core.connect.FirstQuestion
import receptor.core.setup.SetupPlace
import receptor.core.setup.UnfinishedSetup
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import app.receptor.broker.ui.screens.agent.EndedAccess
import app.receptor.broker.ui.screens.agent.toAgentLine
import app.receptor.broker.ui.screens.connect.ReconnectFacts
import app.receptor.broker.ui.screens.connect.finishConnect
import app.receptor.broker.ui.screens.connect.handleReconnect
import app.receptor.broker.ui.screens.connect.toReconnectRoute
import app.receptor.broker.ui.screens.home.buildSignedOutBanner
import app.receptor.broker.ui.screens.settings.buildSignedOutCheck

class ConnectReconnectTest {
    private val withAddress = ReconnectFacts(hasAddress = true)
    private val withoutAddress = ReconnectFacts(hasAddress = false)
    private val tailnet = SignInPath.Tailnet("100.64.0.9")

    private fun connection(clientName: String, name: String = clientName, path: SignInPath = SignInPath.Unknown) = Connection(
        id = "c1",
        clientId = "client-1",
        clientName = clientName,
        redirectUri = "https://client.example/callback",
        grant = "grant-1",
        createdAt = 0,
        lastUsedAt = 0,
        name = name,
        path = path,
    )

    private fun getString(id: Int, args: List<Any>): String {
        val template = StringsXml.getText(id)
        return if (args.isEmpty()) template else template.format(*args.toTypedArray())
    }

    @Test fun `toReconnectRoute opens AddClient in reconnect mode when the address is ready`() {
        assertEquals(
            Route.Connect(ConnectStep.AddClient(ConnectClient.CLAUDE, isReconnect = true)),
            toReconnectRoute(connection("Claude"), withAddress),
        )
        assertEquals(
            Route.Connect(ConnectStep.AddClient(ConnectClient.CLAUDE_CODE, isReconnect = true)),
            toReconnectRoute(connection("Claude Code"), withAddress),
        )
    }

    @Test fun `toReconnectRoute sets up the address first and keeps reconnect for after it`() {
        assertEquals(
            Route.Connect(ConnectStep.SetUpAddress(ConnectClient.CLAUDE, isReconnect = true)),
            toReconnectRoute(connection("Claude"), withoutAddress),
        )
    }

    @Test fun `toReconnectRoute reconnects an unknown client as another MCP client`() {
        assertEquals(
            Route.Connect(ConnectStep.AddClient(ConnectClient.OTHER, isReconnect = true)),
            toReconnectRoute(connection("MCP Inspector"), withAddress),
        )
        assertEquals(
            Route.Connect(ConnectStep.SetUpAddress(ConnectClient.OTHER, isReconnect = true)),
            toReconnectRoute(connection(""), withoutAddress),
        )
    }

    @Test fun `toReconnectRoute opens the Tailscale steps for an agent that signed in over Tailscale`() {
        assertEquals(Route.Connect(ConnectStep.Tailscale), toReconnectRoute(connection("Claude Code", path = tailnet), withAddress))
        assertEquals(Route.Connect(ConnectStep.Tailscale), toReconnectRoute(connection("Claude Code", path = tailnet), withoutAddress))
    }

    @Test fun `every reconnect route is a Connect step that holds the pairing window`() {
        listOf(SignInPath.ThisPhone, SignInPath.Unknown, tailnet).forEach { path ->
            listOf(withAddress, withoutAddress).forEach { facts ->
                val route = assertIs<Route.Connect>(toReconnectRoute(connection("Claude Code", path = path), facts), "$path $facts")
                assertTrue(route.step.shouldHoldPairingWindow, "$path $facts")
            }
        }
    }

    @Test fun `toReconnectRoute opens the terminal page for an agent that signed in on this phone`() {
        listOf(withAddress, withoutAddress).forEach { facts ->
            assertEquals(Route.Connect(ConnectStep.LocalAddress), toReconnectRoute(connection("Claude Code", path = SignInPath.ThisPhone), facts))
        }
    }

    @Test fun `toReconnectRoute keeps the app's steps for an agent that signed in by an unknown route`() {
        assertEquals(
            Route.Connect(ConnectStep.AddClient(ConnectClient.CLAUDE_CODE, isReconnect = true)),
            toReconnectRoute(connection("Claude Code"), withAddress),
        )
        assertEquals(
            Route.Connect(ConnectStep.SetUpAddress(ConnectClient.CLAUDE_CODE, isReconnect = true)),
            toReconnectRoute(connection("Claude Code"), withoutAddress),
        )
    }

    @Test fun `hosted reconnect directs the owner to the AI app without opening pairing`() {
        val nav = Nav()
        val facts = ReconnectFacts(hasAddress = true)
        val hosted = connection("Claude", path = SignInPath.ReceptorAddress)
        buildSignedOutBanner(hosted, nav, { facts }, ::getString).actions.single().onClick()
        assertEquals(Route.ReconnectInApp(hosted.id), nav.current)
    }

    @Test fun `hosted reconnect without a working address opens address setup`() {
        val nav = Nav()
        val facts = ReconnectFacts(hasAddress = false)
        handleReconnect(connection("Claude", path = SignInPath.ReceptorAddress), nav, facts)
        assertEquals(Route.Connect(ConnectStep.SetUpAddress(ConnectClient.CLAUDE, isReconnect = true)), nav.current)
    }

    @Test fun `signed-out banner on Home uses clientName to open AddClient in reconnect mode`() {
        val nav = Nav()
        val banner = buildSignedOutBanner(
            connection(clientName = "Claude", name = "Work phone"),
            nav,
            getReconnectFacts = { withAddress },
            getText = ::getString,
        )

        assertEquals("Work phone can't reach this phone", banner.title)
        assertEquals("Reconnect", banner.actions.single().text)
        banner.actions.single().onClick()

        assertEquals(
            Route.Connect(ConnectStep.AddClient(ConnectClient.CLAUDE, isReconnect = true)),
            nav.current,
        )
    }

    @Test fun `signed-out banner reconnects an unknown client as another MCP client`() {
        val nav = Nav()
        val banner = buildSignedOutBanner(
            connection(clientName = "MCP Inspector"),
            nav,
            getReconnectFacts = { withAddress },
            getText = ::getString,
        )

        banner.actions.single().onClick()

        assertEquals(Route.Connect(ConnectStep.AddClient(ConnectClient.OTHER, isReconnect = true)), nav.current)
    }

    @Test fun `signed-out check in Diagnostics routes known client straight to reconnect`() {
        val nav = Nav()
        val check = buildSignedOutCheck(
            connection(clientName = "Claude Code", name = "Laptop"),
            nav,
            getReconnectFacts = { withAddress },
            getText = ::getString,
        )

        assertEquals("Laptop is signed out and can't reach this phone", check.text)
        assertEquals(Tone.Danger, check.tone)
        assertEquals("Reconnect", check.fix)
        assertNotNull(check.onFix)()

        assertEquals(
            Route.Connect(ConnectStep.AddClient(ConnectClient.CLAUDE_CODE, isReconnect = true)),
            nav.current,
        )
    }

    @Test fun `signed-out banner and check open the Tailscale steps for an agent that signed in over Tailscale`() {
        val fromHome = Nav()
        buildSignedOutBanner(connection("Claude Code", path = tailnet), fromHome, getReconnectFacts = { withAddress }, getText = ::getString)
            .actions.single().onClick()
        assertEquals(Route.Connect(ConnectStep.Tailscale), fromHome.current)

        val fromDiagnostics = Nav()
        assertNotNull(
            buildSignedOutCheck(connection("Claude Code", path = tailnet), fromDiagnostics, getReconnectFacts = { withAddress }, getText = ::getString).onFix,
        )()
        assertEquals(Route.Connect(ConnectStep.Tailscale), fromDiagnostics.current)
    }

    private val expiredKey = connection("Build server", path = SignInPath.WebAddress)
        .copy(kind = ConnectionKind.Key(ceiling = "read_only", hash = "hash"))

    @Test fun `an ended access key says so on Home and offers a new key or disconnecting the old agent`() {
        val nav = Nav()
        var isDisconnectAsked = false
        val banner = buildSignedOutBanner(expiredKey, nav, { withoutAddress }, ::getString) { isDisconnectAsked = true }
        assertEquals("Its access key no longer works.", banner.text)
        assertEquals(listOf("Create access key", "Disconnect"), banner.actions.map { it.text })
        banner.actions.first().onClick()
        assertEquals(Route.Connect(ConnectStep.WebAddress), nav.current)
        assertFalse(isDisconnectAsked)
        banner.actions.last().onClick()
        assertTrue(isDisconnectAsked)
    }

    @Test fun `an ended access key is not called signed out in Diagnostics or on its page`() {
        val check = buildSignedOutCheck(expiredKey, Nav(), { withoutAddress }, ::getString)
        assertEquals("Build server's access key no longer works", check.text)
        assertEquals("Create access key", check.fix)
        assertTrue(toAgentLine(expiredKey, isSignedIn = false, isPaused = false, wasNeverCollected = false, ::getString).endsWith("access key ended"))
        assertEquals("Access key ended · Careful", getString(EndedAccess.toEndedAccess(expiredKey).rowWithMode, listOf("Careful")))
    }

    @Test fun `finishing connect after replacing a signed-out connection replaces the old connection screen`() {
        val nav = Nav()
        nav.push(Route.Connections)
        nav.push(Route.Connection("old-id"))
        nav.push(Route.Connect())
        nav.push(Route.Connect(ConnectStep.AddClient(ConnectClient.CLAUDE)))

        finishConnect(nav, "new-id", {}) { id -> id == "new-id" }

        assertEquals(listOf(Route.Home, Route.Connections, Route.Connection("new-id")), nav.stack.toList())
    }

    @Test fun `finishing connect keeps an existing connection screen when that connection still exists`() {
        val nav = Nav()
        nav.push(Route.Connection("keep-id"))
        nav.push(Route.Connect())

        finishConnect(nav, "new-id", {}) { id -> id == "keep-id" || id == "new-id" }

        assertEquals(listOf(Route.Home, Route.Connection("keep-id")), nav.stack.toList())
    }

    @Test fun `pressing Done ends the waiting question for good, even when the agent is used or signs in later`() {
        for (chosen in FirstQuestion.entries) {
            var place = SetupPlace().asking(chosen).choosing(ConnectClient.CLAUDE)
            val connected = connection("Claude")
            finishConnect(Nav(), connected.id, { place = place.forgettingQuestion(isSigningIn = false) }) { true }
            for (later in listOf(connected, connected.copy(lastUsedAt = 5), connected.copy(signedInAt = 9))) {
                assertNull(UnfinishedSetup.find(place, isSetUp = true, listOf(later), ready = null, nowMs = 10))
            }
        }
    }

    @Test fun `finishing connect from setup or connections returns to its normal destination`() {
        val fromConnections = Nav()
        fromConnections.push(Route.Connections)
        fromConnections.push(Route.Connect())
        finishConnect(fromConnections, "new-id", {}) { false }
        assertEquals(listOf(Route.Home, Route.Connections), fromConnections.stack.toList())

        val fromSetup = Nav()
        fromSetup.push(Route.Setup)
        fromSetup.push(Route.Connect())
        finishConnect(fromSetup, "new-id", {}) { false }
        assertEquals(listOf(Route.Home), fromSetup.stack.toList())
    }
}
