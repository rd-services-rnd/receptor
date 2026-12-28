package app.receptor.broker.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class NavOpenHomeTest {
    @Test fun `opening Home leaves whatever page the owner was last on`() {
        val nav = Nav()
        nav.push(Route.Settings)
        nav.push(Route.Updates)
        nav.openHomeUnlessInSetup()
        assertEquals(listOf<Route>(Route.Home), nav.stack.toList())
    }

    @Test fun `opening Home keeps an unfinished setup in front`() {
        val nav = Nav()
        nav.reset(Route.Setup)
        nav.openHomeUnlessInSetup()
        assertEquals(Route.Setup, nav.current)
    }
}
