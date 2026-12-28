package receptor.core.prefs

import kotlin.test.Test
import kotlin.test.assertEquals

class SetupStepTest {
    @Test fun `each setup step keeps the key its skip is stored under`() {
        assertEquals(
            mapOf(
                SetupStep.NOTIFICATIONS to "notifications",
                SetupStep.LOCK_SCREEN to "fullscreen",
                SetupStep.BACKGROUND to "battery",
                SetupStep.TILE to "tile",
            ),
            SetupStep.entries.associateWith { it.key },
        )
    }
}
