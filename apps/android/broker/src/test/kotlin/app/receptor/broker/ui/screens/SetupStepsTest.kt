package app.receptor.broker.ui.screens

import kotlin.test.Test
import kotlin.test.assertEquals
import app.receptor.broker.ui.screens.setup.SetupReadiness

class SetupStepsTest {
    @Test
    fun `phone readiness keeps the skip keys and displays checks in wizard order`() {
        assertEquals(
            listOf("notifications", "fullscreen", "battery", "tile"),
            SetupReadiness.entries.map { it.step.key },
        )
    }
}
