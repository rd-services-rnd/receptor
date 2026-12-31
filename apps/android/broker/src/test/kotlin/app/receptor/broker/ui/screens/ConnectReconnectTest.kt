package app.receptor.broker.ui.screens

import app.receptor.broker.StringsXml
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.Route
import app.receptor.uikit.page.Tone
import receptor.core.auth.Connection
import receptor.core.auth.ConnectionKind
import receptor.core.auth.SignInPath
import receptor.core.connect.ConnectStep
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import app.receptor.broker.ui.screens.agent.EndedAccess
import app.receptor.broker.ui.screens.agent.toAgentLine
import app.receptor.broker.ui.screens.connect.finishConnect
import app.receptor.broker.ui.screens.home.buildSignedOutBanner
import app.receptor.broker.ui.screens.settings.buildSignedOutCheck

class ConnectReconnectTest {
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

    @Test fun `a signed-out agent has one way to reconnect on Home and in Diagnostics`() {
        var renewed = 0
        val laptop = connection(clientName = "Claude Code", name = "Laptop")
        val banner = buildSignedOutBanner(laptop, { renewed++ }, ::getString)
        assertEquals("Laptop can't reach this phone", banner.title)
        assertEquals("Reconnect", banner.actions.single().text)
        banner.actions.single().onClick()

        val check = buildSignedOutCheck(laptop, { renewed++ }, ::getString)
        assertEquals("Laptop is signed out and can't reach this phone", check.text)
        assertEquals(Tone.Danger, check.tone)
        assertEquals("Reconnect", check.fix)
        assertNotNull(check.onFix)()
        assertEquals(2, renewed)
    }

    private val expiredKey = connection("Build server", path = SignInPath.WebAddress)
        .copy(kind = ConnectionKind.Key(ceiling = "read_only", hash = "hash"))

    @Test fun `an ended access key says so on Home and offers a new key or disconnecting the old agent`() {
        var isRenewed = false
        var isDisconnectAsked = false
        val banner = buildSignedOutBanner(expiredKey, { isRenewed = true }, ::getString) { isDisconnectAsked = true }
        assertEquals("Its access key no longer works.", banner.text)
        assertEquals(listOf("Create access key", "Disconnect"), banner.actions.map { it.text })
        banner.actions.first().onClick()
        assertTrue(isRenewed)
        assertFalse(isDisconnectAsked)
        banner.actions.last().onClick()
        assertTrue(isDisconnectAsked)
    }

    @Test fun `an ended access key is not called signed out in Diagnostics or on its page`() {
        val check = buildSignedOutCheck(expiredKey, {}, ::getString)
        assertEquals("Build server's access key no longer works", check.text)
        assertEquals("Create access key", check.fix)
        assertTrue(toAgentLine(expiredKey, isSignedIn = false, isPaused = false, wasNeverCollected = false, ::getString).endsWith("access key ended"))
        assertEquals("Access key ended · Careful", getString(EndedAccess.toEndedAccess(expiredKey).rowWithMode, listOf("Careful")))
    }

    @Test fun `finishing after replacing a signed-out connection replaces the old connection screen`() {
        val nav = Nav()
        nav.push(Route.Connections)
        nav.push(Route.Connection("old-id"))
        nav.push(Route.Setup)

        finishConnect(nav, "new-id") { id -> id == "new-id" }

        assertEquals(listOf(Route.Home, Route.Connections, Route.Connection("new-id")), nav.stack.toList())
    }

    @Test fun `finishing keeps an existing connection screen when that connection still exists`() {
        val nav = Nav()
        nav.push(Route.Connection("keep-id"))
        nav.push(Route.Setup)

        finishConnect(nav, "new-id") { id -> id == "keep-id" || id == "new-id" }

        assertEquals(listOf(Route.Home, Route.Connection("keep-id")), nav.stack.toList())
    }

    @Test fun `finishing returns to the page that opened set-up`() {
        for (opener in listOf(Route.Home, Route.Connections)) for (way in listOf(null, Route.Connect(ConnectStep.OtherWays))) {
            val nav = Nav()
            nav.pushOrReturnTo(opener)
            nav.push(Route.Setup)
            way?.let(nav::push)
            finishConnect(nav, "new-id") { false }
            assertEquals(listOf(Route.Home, opener).distinct(), nav.stack.toList())
        }
    }
}
