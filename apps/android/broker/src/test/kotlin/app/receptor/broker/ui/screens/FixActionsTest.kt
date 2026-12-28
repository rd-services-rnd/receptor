package app.receptor.broker.ui.screens

import app.receptor.broker.StringsXml
import app.receptor.broker.ui.Route
import receptor.core.abilities.AbilityId
import receptor.core.activity.Fix
import receptor.core.net.SitePattern
import receptor.core.net.SitePatternResult
import kotlin.test.Test
import kotlin.test.assertEquals
import app.receptor.broker.ui.screens.activity.FixActions

class FixActionsTest {
    private val done = mutableListOf<String>()

    private val fixes = FixActions(
        openRequest = { done += "open request $it" },
        askToTurnOnPhoneAbility = { done += "ask to turn on $it on this phone" },
        askToTurnOnAgentAbility = { ability, agent -> done += "ask to turn on $ability for $agent" },
        pushAndroidAccess = { done += "open Android access for $it" },
        push = { done += "open $it" },
        askToAllowSite = { done += "ask to allow ${it.canonical}" },
    )

    private fun run(fix: Fix): Pair<String, List<String>> {
        done.clear()
        val (label, action) = fixes.toAction(fix) { id, args -> StringsXml.getText(id).format(*args.toTypedArray()) }
        action()
        return label to done.toList()
    }

    @Test fun `turn on asks the owner to turn the ability on, on this phone or for the agent`() {
        assertEquals("Turn on" to listOf("ask to turn on LOCATION on this phone"), run(Fix.TurnOnPhoneAbility(AbilityId.LOCATION)))
        assertEquals("Turn on" to listOf("ask to turn on MESSAGES for c1"), run(Fix.TurnOnAgentAbility(AbilityId.MESSAGES, "c1")))
    }

    @Test fun `review opens the request it names`() {
        assertEquals("Review" to listOf("open request r1"), run(Fix.Review("r1")))
    }

    @Test fun `a fix that only opens a page is labelled by the page or the change made there`() {
        assertEquals("Open People" to listOf("open ${Route.People}"), run(Fix.AddToPeople))
        assertEquals("Change mode" to listOf("open ${Route.Mode("c1")}"), run(Fix.ChangeMode("c1")))
        assertEquals("Allow access" to listOf("open Android access for SCREEN"), run(Fix.AllowAndroidAccess(AbilityId.SCREEN)))
    }

    @Test fun `allow names the site and asks the owner to allow it`() {
        val site = (SitePattern.parse("example.com") as SitePatternResult.Valid).pattern
        assertEquals("Allow example.com" to listOf("ask to allow example.com"), run(Fix.AllowSite(site)))
    }
}
