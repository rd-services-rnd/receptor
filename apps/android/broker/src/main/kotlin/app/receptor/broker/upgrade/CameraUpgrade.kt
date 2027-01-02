package app.receptor.broker.upgrade

import app.receptor.broker.BrokerLog
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.ReceptorJson
import receptor.core.abilities.AbilityId
import receptor.core.prefs.StoredAgent
import receptor.core.prefs.StoredSwitch

internal fun keepsCamera(shared: String?, risky: String?, grant: String?, agent: String?): Boolean =
    StoredSwitch.parse(shared).isOn && StoredSwitch.parse(risky).isOn && StoredSwitch.parse(grant).isOn &&
        StoredAgent.parse(agent, BrokerLog::recordFailure)?.settings?.canAct == true

internal fun withoutCameraRisk(stored: String): String {
    val row = try {
        ReceptorJson.parseToJsonElement(stored) as? JsonObject ?: return stored
    } catch (failure: IllegalArgumentException) {
        BrokerLog.recordFailure("Invalid agent during camera upgrade")
        return stored
    }
    val risks = row[RISKS] as? JsonArray ?: return stored
    val camera = JsonPrimitive(AbilityId.CAMERA.key)
    if (camera !in risks) return stored
    return JsonObject(row + (RISKS to JsonArray(risks.filterNot { it == camera }))).toString()
}

private const val RISKS = "riskyAbilities"
