package receptor.core.policy

import kotlin.test.Test
import kotlin.test.assertEquals

class CameraAccessTest {
    @Test fun amongTheModesOnlyFullAccessOpensCameraThroughScreen() {
        assertEquals(CameraAccess.BLOCKED, CameraAccess.forAgent(null))
        assertEquals(CameraAccess.BLOCKED, CameraAccess.forAgent(AgentMode.READ_ONLY.settings))
        assertEquals(CameraAccess.ASK_EACH_TIME, CameraAccess.forAgent(AgentMode.ASK_ME_FIRST.settings))
        for (mode in listOf(AgentMode.CAREFUL, AgentMode.TRUSTED, AgentMode.AUTOPILOT)) {
            assertEquals(CameraAccess.FOREGROUND, CameraAccess.forAgent(mode.settings))
        }
        assertEquals(CameraAccess.THROUGH_SCREEN, CameraAccess.forAgent(AgentMode.FULL_ACCESS.settings))
    }

    @Test fun aCustomAgentOpensCameraThroughScreenOnlyWithTheCameraAbilityAndOnlyWhileItActsWithoutAskingEachStep() {
        val withCamera = AgentMode.CAREFUL.settings.copy(riskyAbilities = setOf(RiskyAbilityId.CAMERA))
        assertEquals(CameraAccess.THROUGH_SCREEN, CameraAccess.forAgent(withCamera))
        assertEquals(CameraAccess.ASK_EACH_TIME, CameraAccess.forAgent(withCamera.copy(asksEveryStep = true)))
        assertEquals(CameraAccess.BLOCKED, CameraAccess.forAgent(withCamera.copy(canAct = false)))
        val everythingElse = AgentMode.FULL_ACCESS.settings.copy(riskyAbilities = RiskyAbilityId.entries.toSet() - RiskyAbilityId.CAMERA)
        assertEquals(CameraAccess.FOREGROUND, CameraAccess.forAgent(everythingElse))
    }
}
