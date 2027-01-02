package receptor.core.policy

import kotlin.test.Test
import kotlin.test.assertEquals

class CameraAccessTest {
    @Test fun onlyNamedFullAccessOpensCameraThroughScreen() {
        assertEquals(CameraAccess.BLOCKED, CameraAccess.forAgent(null))
        for (mode in AgentMode.entries) {
            val expected = when (mode) {
                AgentMode.READ_ONLY -> CameraAccess.BLOCKED
                AgentMode.FULL_ACCESS -> CameraAccess.THROUGH_SCREEN
                AgentMode.AUTOPILOT -> CameraAccess.FOREGROUND
                else -> CameraAccess.ASK_SESSION
            }
            assertEquals(expected, CameraAccess.forAgent(AgentRecord.build(mode)))
            val custom = AgentRecord(ModeChoice.Custom, mode.settings)
            assertEquals(if (mode.settings.canAct) CameraAccess.ASK_SESSION else CameraAccess.BLOCKED, CameraAccess.forAgent(custom))
        }
    }
}
