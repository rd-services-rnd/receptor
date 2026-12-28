package app.receptor.broker.ui.screens

import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.Route
import app.receptor.broker.ui.screens.agent.WayToReach
import app.receptor.broker.ui.screens.agent.listWaysToReach
import app.receptor.broker.ui.screens.connect.openOwnServer
import receptor.core.auth.Connection
import receptor.core.auth.SignInPath
import receptor.core.connect.ConnectStep
import receptor.core.connect.TailscaleStatus
import kotlin.test.Test
import kotlin.test.assertEquals

class WaysToReachTest {
    private fun connection(path: SignInPath) = Connection(
        id = "c1",
        clientId = "client-1",
        clientName = "Agent",
        redirectUri = "http://127.0.0.1:4000/callback",
        grant = "grant-1",
        createdAt = 0,
        lastUsedAt = 0,
        path = path,
    )

    private fun list(
        hasWebAddress: Boolean = false,
        tailscale: TailscaleStatus = TailscaleStatus.MISSING,
        hasTailnetAddress: Boolean = false,
        paths: List<SignInPath> = emptyList(),
    ) = listWaysToReach(hasWebAddress, tailscale, hasTailnetAddress, paths.map(::connection))

    @Test fun `with nothing set up only the address is listed`() {
        assertEquals(listOf(WayToReach.ADDRESS), list(paths = listOf(SignInPath.ReceptorAddress, SignInPath.Unknown)))
    }

    @Test fun `everything in use is listed with the address first`() {
        assertEquals(
            WayToReach.entries,
            list(hasWebAddress = true, tailscale = TailscaleStatus.CONNECTED, hasTailnetAddress = true, paths = listOf(SignInPath.ThisPhone)),
        )
    }

    @Test fun `Tailscale is listed when it is installed or reports an address`() {
        assertEquals(listOf(WayToReach.ADDRESS, WayToReach.TAILSCALE), list(tailscale = TailscaleStatus.OFF))
        assertEquals(listOf(WayToReach.ADDRESS, WayToReach.TAILSCALE), list(hasTailnetAddress = true))
    }

    @Test fun `a chosen own server opens its address page and never the app picker`() {
        val nav = Nav()
        nav.push(Route.Connect(ConnectStep.OtherWays))
        openOwnServer(nav, "relay.example")
        assertEquals(Route.Connect(ConnectStep.ManageAddress), nav.current)
    }

    @Test fun `with no own server the row asks for one`() {
        val nav = Nav()
        openOwnServer(nav, null)
        assertEquals(Route.AddRelay(), nav.current)
    }
}
