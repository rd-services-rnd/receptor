package app.receptor.broker.ui.screens

import androidx.compose.runtime.saveable.SaverScope
import kotlin.test.Test
import kotlin.test.assertEquals
import receptor.core.abilities.GrantFlow
import app.receptor.broker.ui.screens.abilities.GrantFlowSaver

class GrantFlowSaverTest {
    private val scope = SaverScope { true }

    private fun roundTrip(flow: GrantFlow): GrantFlow = with(GrantFlowSaver) { restore(checkNotNull(scope.save(flow))) }!!

    @Test
    fun `an idle flow is restored idle`() {
        assertEquals(GrantFlow.Idle, roundTrip(GrantFlow.Idle))
    }

    @Test
    fun `a started flow is restored with the counts it started at`() {
        assertEquals(GrantFlow.Started(grantedAtStart = 0, resumesAtStart = 1, waitsForShellReport = false), roundTrip(GrantFlow.Started(grantedAtStart = 0, resumesAtStart = 1, waitsForShellReport = false)))
        assertEquals(GrantFlow.Started(grantedAtStart = 3, resumesAtStart = 7, waitsForShellReport = true), roundTrip(GrantFlow.Started(grantedAtStart = 3, resumesAtStart = 7, waitsForShellReport = true)))
    }

    @Test
    fun `a saved flow that is not two counts is restored idle`() {
        assertEquals(GrantFlow.Idle, with(GrantFlowSaver) { restore(listOf(2)) })
    }
}
