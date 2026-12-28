package app.receptor.broker

import app.receptor.broker.agents.parsePaused
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AccessTest {
    @Test fun missingAndStoredPauseStatesKeepTheirMeaning() {
        for ((stored, paused) in mapOf(null to false, "0" to false, "1" to true)) {
            assertEquals(paused, parsePaused(stored) { error(it) })
        }
    }

    @Test fun malformedPauseStatesCloseAccessAndRecordOnlyTheFailure() {
        for (stored in listOf("", "true", "2", " 0")) {
            val failures = mutableListOf<String>()
            assertTrue(parsePaused(stored, failures::add))
            assertEquals(listOf("Invalid stored pause state"), failures)
        }
    }
}
