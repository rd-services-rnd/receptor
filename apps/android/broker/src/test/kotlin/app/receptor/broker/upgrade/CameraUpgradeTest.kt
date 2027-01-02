package app.receptor.broker.upgrade

import receptor.core.policy.AgentMode
import receptor.core.policy.AgentRecord
import receptor.core.policy.ModeChoice
import receptor.core.prefs.StoredAgent
import kotlin.test.Test
import kotlin.test.assertEquals

class CameraUpgradeTest {
    @Test fun onlyAnActingAgentWithAllThreeSwitchesKeepsCamera() {
        val switches = listOf(null, "0", "1", "invalid")
        for (phone in switches) for (risk in switches) for (grant in switches) {
            for (mode in AgentMode.entries) {
                val agent = StoredAgent.toStored(AgentRecord.build(mode))
                val expected = phone == "1" && risk == "1" && grant == "1" && mode != AgentMode.READ_ONLY
                assertEquals(expected, keepsCamera(phone, risk, grant, agent))
            }
        }
    }

    @Test fun fullAccessAndCustomLoseOnlyTheCameraRisk() {
        val full = AgentRecord.build(AgentMode.FULL_ACCESS)
        for (agent in listOf(full, full.copy(choice = ModeChoice.Custom))) {
            val stored = StoredAgent.toStored(agent)
            val old = stored.dropLast(2) + ""","camera"]}"""
            val upgraded = withoutCameraRisk(old)
            assertEquals(agent, StoredAgent.parse(upgraded) { error(it) })
            assertEquals(true, keepsCamera("1", "1", "1", upgraded))
        }
    }
}
