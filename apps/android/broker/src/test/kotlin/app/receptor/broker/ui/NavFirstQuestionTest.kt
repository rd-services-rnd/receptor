package app.receptor.broker.ui

import receptor.core.connect.ConnectClient
import receptor.core.connect.ConnectStep
import kotlin.test.Test
import kotlin.test.assertEquals

class NavFirstQuestionTest {
    private val adding = Route.Connect(ConnectStep.AddClient(ConnectClient.CLAUDE))

    @Test fun `the first question opens on the page that was waiting for the app`() {
        val nav = Nav()
        nav.reset(Route.Setup)
        nav.push(adding)
        nav.push(Route.Activity())
        nav.openFirstQuestion()
        assertEquals(adding, nav.current)
    }

    @Test fun `the first question opens on Home when that page is gone`() {
        val nav = Nav()
        nav.push(Route.Connections)
        nav.openFirstQuestion()
        assertEquals(Route.Home, nav.current)
    }
}
