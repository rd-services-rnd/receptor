package app.receptor.broker.ui.screens

import app.receptor.broker.activity.ActivityFeed.Kind
import app.receptor.broker.activity.ActivityFeed.Line
import receptor.core.abilities.AbilityId
import receptor.core.activity.Fix
import kotlin.test.Test
import kotlin.test.assertEquals
import app.receptor.broker.ui.screens.activity.listLinesNotOnCards

class HomeFeedTest {
    private val request = Line(Kind.ASKED, 3_000, "c1", "Claude", "Asked to send a text", "Waiting for you", pendingRequestId = "r1")
    private val refusal = Line(Kind.REFUSED, 2_000, "c1", "Claude", "Couldn't read your notifications", "Claude can't use Notifications")
    private val read = Line(Kind.READ, 1_000, "c1", "Claude", "Checked the battery")

    private val fixes = mapOf(
        request to Fix.Review("r1"),
        refusal to Fix.TurnOnAgentAbility(AbilityId.NOTIFICATIONS, "c1"),
    )

    private fun shown(vararg onCards: Fix) = listLinesNotOnCards(listOf(request, refusal, read), onCards.toSet()) { fixes[it] }

    @Test fun `a line whose fix a card already offers is left out of Home's feed`() {
        assertEquals(listOf(refusal, read), shown(Fix.Review("r1")))
        assertEquals(listOf(request, read), shown(Fix.TurnOnAgentAbility(AbilityId.NOTIFICATIONS, "c1")))
        assertEquals(listOf(read), shown(Fix.Review("r1"), Fix.TurnOnAgentAbility(AbilityId.NOTIFICATIONS, "c1")))
    }

    @Test fun `a line keeps its place when no card offers its fix`() {
        assertEquals(listOf(request, refusal, read), shown())
        assertEquals(listOf(request, refusal, read), shown(Fix.Review("r2"), Fix.TurnOnAgentAbility(AbilityId.NOTIFICATIONS, "c2")))
    }
}
