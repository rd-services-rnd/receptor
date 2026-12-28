package app.receptor.broker.ui.screens

import app.receptor.broker.problems.StoppedConnection
import app.receptor.broker.ui.screens.home.findStoppedConnectionToShow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import receptor.core.doctor.ShellCondition

class ConnectionCardsTest {
    private val startFailed = ShellCondition.StartFailed("port in use")
    private val silent = ShellCondition.Silent(null)

    @Test fun `a connection that couldn't start or has gone quiet shows its card`() {
        assertEquals(StoppedConnection(didStart = false), findStoppedConnectionToShow(startFailed, isSetupDone = true))
        assertEquals(StoppedConnection(didStart = true), findStoppedConnectionToShow(silent, isSetupDone = true))
        assertEquals(StoppedConnection(didStart = true), findStoppedConnectionToShow(ShellCondition.Silent(600_000), isSetupDone = true))
    }

    @Test fun `the stopped card waits for setup to finish`() {
        assertNull(findStoppedConnectionToShow(silent, isSetupDone = false))
        assertEquals(StoppedConnection(didStart = false), findStoppedConnectionToShow(startFailed, isSetupDone = false))
    }

    @Test fun `a paused, starting or answering connection shows no card`() {
        listOf(ShellCondition.Paused, ShellCondition.Starting, ShellCondition.NotRunning(1_000), ShellCondition.Reporting(30_000)).forEach {
            assertNull(findStoppedConnectionToShow(it, isSetupDone = true))
        }
    }
}
