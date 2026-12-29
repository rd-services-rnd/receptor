package app.receptor.broker.ui

import receptor.core.connect.ConnectClient
import receptor.core.connect.ConnectStep
import kotlin.test.Test
import kotlin.test.assertEquals

class NavSignInReturnTest {
    @Test fun aRefusedOrDeclinedSignInDuringSetUpEndsOnTheSignInPage() {
        val step = ConnectStep.SetUpAddress(ConnectClient.CLAUDE)
        val nav = Nav()
        nav.reset(Route.Setup)
        nav.returnFromSignIn(step, isRefused = true)
        assertEquals(Route.Setup, nav.current)
        nav.returnFromSignIn(step)
        assertEquals(Route.Connect(step), nav.current)
        nav.returnToSetupSignIn()
        assertEquals(Route.Setup, nav.current)
    }

    @Test fun outsideSetUpTheSignInPageKeepsItsPlaceAndShowsWhatHappened() {
        val step = ConnectStep.SetUpAddress(ConnectClient.CLAUDE)
        val nav = Nav()
        nav.returnFromSignIn(step, isRefused = true)
        nav.returnToSetupSignIn()
        assertEquals(Route.Connect(step), nav.current)
    }
}
