package app.receptor.broker.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import receptor.core.connect.ConnectStep

class NavTermsTest {
    @Test fun `Home opens before the terms only while the server can't run`() {
        assertEquals(false, Nav().needsTerms(hasAccepted = false, isServerAllowed = false))
        assertEquals(true, Nav().needsTerms(hasAccepted = false, isServerAllowed = true))
    }

    @Test fun `every other page asks for the terms first, except set-up, which asks on its own page`() {
        for (route in listOf(Route.Abilities, Route.Settings, Route.Activity(), Route.Connect(ConnectStep.OtherWays), Route.Connections)) for (isServerAllowed in listOf(false, true)) {
            val nav = Nav().apply { push(route) }
            assertEquals(true, nav.needsTerms(hasAccepted = false, isServerAllowed), "$route")
            assertEquals(false, nav.needsTerms(hasAccepted = true, isServerAllowed), "$route")
        }
        assertEquals(false, Nav().apply { push(Route.Setup) }.needsTerms(hasAccepted = false, isServerAllowed = false))
    }
}
