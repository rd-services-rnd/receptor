package app.receptor.broker.ui

import receptor.core.connect.ConnectStep
import kotlin.test.Test
import kotlin.test.assertEquals

class NavSignInReturnTest {
    private val address = Route.Connect(ConnectStep.ManageAddress)

    private fun returnTo(vararg above: Route, isSetupShown: Boolean = false): List<Route> {
        val nav = Nav()
        above.forEach(nav::push)
        nav.returnFromSignIn(isSetupShown)
        nav.returnFromSignIn(isSetupShown)
        return nav.stack.toList()
    }

    @Test fun `a sign-in during set-up comes back to set-up`() {
        assertEquals(listOf(Route.Home, Route.Setup), returnTo(Route.Setup))
        assertEquals(listOf(Route.Home, Route.Setup), returnTo(Route.Setup, Route.Connect(ConnectStep.OtherWays)))
        assertEquals(listOf(Route.Home, address, Route.Setup), returnTo(address, Route.Setup))
    }

    @Test fun `a sign-in from the address page comes back to it`() {
        assertEquals(listOf(Route.Home, address), returnTo(address))
        assertEquals(listOf(Route.Home, Route.Setup, address), returnTo(Route.Setup, address))
    }

    @Test fun `after Android closed the app the saved place decides`() {
        assertEquals(listOf(Route.Home, Route.Setup), returnTo(isSetupShown = true))
        assertEquals(listOf(Route.Home, address), returnTo(isSetupShown = false))
    }
}
