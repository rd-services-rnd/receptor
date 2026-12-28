package receptor.core.abilities

import kotlin.test.Test
import kotlin.test.assertEquals
import receptor.core.abilities.GrantFlow.Outcome

class GrantFlowTest {
    @Test
    fun `a grant that arrives before the owner began granting changes nothing`() {
        assertEquals(Outcome.WAIT, GrantFlow.Idle.toOutcome(grantedNow = 2, isChosen = false, resumesNow = 5))
        assertEquals(Outcome.WAIT, GrantFlow.Idle.toOutcome(grantedNow = 2, isChosen = true, resumesNow = 5))
    }

    @Test
    fun `a grant after the owner began granting saves the choice when the ability was not chosen`() {
        val flow = GrantFlow.Idle.toStarted(grantedNow = 0, resumesNow = 1)
        assertEquals(Outcome.SAVE_CHOICE_ON, flow.toOutcome(grantedNow = 1, isChosen = false, resumesNow = 2))
    }

    @Test
    fun `a grant after the owner began granting only refreshes the screens when the ability was already chosen`() {
        val flow = GrantFlow.Idle.toStarted(grantedNow = 1, resumesNow = 1)
        assertEquals(Outcome.REFRESH_SCREENS, flow.toOutcome(grantedNow = 2, isChosen = true, resumesNow = 2))
    }

    @Test
    fun `no new grant keeps waiting until the owner comes back`() {
        val flow = GrantFlow.Idle.toStarted(grantedNow = 2, resumesNow = 3)
        assertEquals(Outcome.WAIT, flow.toOutcome(grantedNow = 2, isChosen = false, resumesNow = 3))
        assertEquals(Outcome.WAIT, flow.toOutcome(grantedNow = 1, isChosen = false, resumesNow = 3))
    }

    @Test
    fun `coming back with no new grant gives the flow up so a later grant cannot turn the ability on`() {
        val flow = GrantFlow.Idle.toStarted(grantedNow = 0, resumesNow = 3)
        assertEquals(Outcome.GIVE_UP, flow.toOutcome(grantedNow = 0, isChosen = false, resumesNow = 4))
        assertEquals(Outcome.GIVE_UP, flow.toOutcome(grantedNow = 0, isChosen = true, resumesNow = 4))
    }

    @Test
    fun `a grant that is there when the owner comes back wins over giving up`() {
        val flow = GrantFlow.Idle.toStarted(grantedNow = 0, resumesNow = 3)
        assertEquals(Outcome.SAVE_CHOICE_ON, flow.toOutcome(grantedNow = 1, isChosen = false, resumesNow = 4))
    }

    @Test
    fun `a Shell grant keeps waiting after the owner comes back because its report arrives later`() {
        val flow = GrantFlow.Idle.toStarted(grantedNow = 0, resumesNow = 3, waitsForShellReport = true)
        assertEquals(Outcome.WAIT, flow.toOutcome(grantedNow = 0, isChosen = false, resumesNow = 4))
        assertEquals(Outcome.SAVE_CHOICE_ON, flow.toOutcome(grantedNow = 1, isChosen = false, resumesNow = 4))
    }

    @Test
    fun `a flow that has started keeps its first counts`() {
        val flow = GrantFlow.Idle.toStarted(grantedNow = 1, resumesNow = 2).toStarted(grantedNow = 3, resumesNow = 4)
        assertEquals(GrantFlow.Started(grantedAtStart = 1, resumesAtStart = 2, waitsForShellReport = false), flow)
    }
}
