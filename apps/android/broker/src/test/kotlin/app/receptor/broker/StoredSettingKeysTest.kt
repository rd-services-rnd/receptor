package app.receptor.broker

import app.receptor.broker.risk.Risks
import receptor.core.abilities.AbilityId
import receptor.core.policy.RiskLevel
import receptor.core.policy.RiskyAbilityId
import receptor.core.prefs.StoredKey.Family
import kotlin.test.Test
import kotlin.test.assertEquals

class StoredSettingKeysTest {
    @Test fun riskySwitchesKeepTheirStoredKeys() {
        assertEquals(listOf(
            "risk_read_codes", "risk_pass_codes", "risk_passwords", "risk_settings", "risk_permissions",
            "risk_full_access", "risk_unlock_pin", "risk_self_screens", "risk_self_approve", "risk_camera",
        ), Risks.Switch.entries.map { Family.RISK.toKey(it.id).value })
    }

    @Test fun riskySwitchesKeepTheirLevels() {
        assertEquals(listOf(
            RiskLevel.HIGH, RiskLevel.HIGH, RiskLevel.HIGH, RiskLevel.SEVERE, RiskLevel.SEVERE,
            RiskLevel.HIGHEST, RiskLevel.HIGHEST, RiskLevel.HIGHEST, RiskLevel.HIGHEST, RiskLevel.HIGHEST,
        ), Risks.Switch.entries.map { it.level })
        assertEquals(RiskyAbilityId.entries, Risks.Switch.entries.map { it.ability })
    }

    @Test fun agentRecordsKeepTheirStoredKey() {
        assertEquals("agent_c1", Family.AGENT.toKey("c1").value)
        assertEquals("wide_access_c1", Family.WIDE_ACCESS.toKey("c1").value)
    }

    @Test fun abilitiesKeepTheirStoredKeys() {
        assertEquals(listOf(
            "ability_notifications", "ability_screen", "ability_health", "ability_location", "ability_messages",
            "ability_contacts", "ability_files", "ability_usage", "ability_sensors", "ability_agent_notifications", "ability_camera", "ability_playback",
        ), AbilityId.entries.map { Family.ABILITY.toKey(it.key).value })
    }

    @Test fun trafficPathsKeepTheirStoredAndHeartbeatKeys() {
        assertEquals(listOf("traffic_tailnet", "traffic_local", "traffic_public"),
            receptor.core.wire.TrafficPath.entries.map { Family.TRAFFIC.toKey(it.key).value })
        assertEquals(listOf("traffic_tailnet", "traffic_local", "traffic_public"),
            receptor.core.wire.TrafficPath.entries.map { it.heartbeatKey })
    }
}
