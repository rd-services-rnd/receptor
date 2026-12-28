package app.receptor.broker.health

import app.receptor.broker.BrokerApp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.Record
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.abilities.AbilityId
import receptor.core.abilities.HealthChoice
import receptor.core.cli.CommandFailure
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import kotlin.reflect.KClass

internal class HealthAccess private constructor(private val usable: Set<String>) {
    fun canRead(type: KClass<out Record>): Boolean = HealthPermission.getReadPermission(type) in usable

    fun canWrite(type: KClass<out Record>): Boolean = HealthPermission.getWritePermission(type) in usable

    fun requireRead(name: String, type: KClass<out Record>) {
        if (!canRead(type)) throw refuse("read", name)
    }

    fun requireWrite(name: String, type: KClass<out Record>) {
        if (!canWrite(type)) throw refuse("write", name)
    }

    fun toTypeRows(): List<JsonObject> = HealthRecordTypes.all.map { (name, type) ->
        buildJsonObject {
            put("type", name)
            put("readable", canRead(type))
            if (type in HealthRecordTypes.writable.values) put("writable", canWrite(type))
        }
    }

    private fun refuse(verb: String, name: String): CommandFailure =
        Reasons.fail(Reason.ABILITY_OFF, "Receptor may not $verb $name.", "The owner can choose it in Receptor, under Abilities, Health.")

    companion object {
        fun of(chosen: Set<String>, granted: Set<String>) = HealthAccess(HealthChoice.listUsable(chosen, granted))

        suspend fun open(app: BrokerApp, client: HealthConnectClient) =
            of(app.prefs.chosen(AbilityId.HEALTH), client.permissionController.getGrantedPermissions())
    }
}
