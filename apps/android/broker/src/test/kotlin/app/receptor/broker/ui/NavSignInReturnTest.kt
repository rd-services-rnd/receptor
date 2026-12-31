package app.receptor.broker.ui

import receptor.core.connect.ConnectClient
import receptor.core.connect.ConnectStep
import kotlin.test.Test
import kotlin.test.assertEquals

class NavSignInReturnTest {
    @Test fun aSignInDuringSetUpComesBackToSetUp() {
        val nav = Nav()
        nav.reset(Route.Setup)
        nav.returnFromSignIn(destination = null)
        assertEquals(listOf(Route.Home, Route.Setup), nav.stack)
        nav.push(Route.Connect(ConnectStep.OtherWays))
        nav.returnFromSignIn(ConnectStep.SetUpAddress(ConnectClient.CLAUDE))
        assertEquals(listOf(Route.Home, Route.Setup), nav.stack)
    }

    @Test fun aSignInFromTheAddressPageComesBackToIt() {
        val nav = Nav()
        nav.reset(Route.Setup)
        nav.pushAddress()
        nav.returnFromSignIn(destination = null)
        assertEquals(Route.Connect(ConnectStep.ManageAddress), nav.current)
    }

    @Test fun outsideSetUpTheSignInPageKeepsItsPlaceAndShowsWhatHappened() {
        val step = ConnectStep.SetUpAddress(ConnectClient.CLAUDE)
        val nav = Nav()
        nav.returnFromSignIn(step)
        assertEquals(Route.Connect(step), nav.current)
    }
}
