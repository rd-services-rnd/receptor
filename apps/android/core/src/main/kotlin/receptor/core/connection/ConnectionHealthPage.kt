package receptor.core.connection

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import receptor.core.ReceptorJson
import receptor.core.audit.AgentCalls
import receptor.core.audit.AuditEntry
import java.time.Instant
import java.time.ZoneId

@Serializable
data class ConnectionHealthPage(val connections: List<ConnectionHealth>) {
    fun toJson(): JsonObject = JSON.encodeToJsonElement(serializer(), this).jsonObject

    companion object {
        private val JSON = Json(ReceptorJson) { explicitNulls = true }

        fun parse(element: JsonElement): ConnectionHealthPage = JSON.decodeFromJsonElement(serializer(), element)

        fun build(facts: List<ConnectionHealth.Facts>, callsSinceDayStart: List<AuditEntry>, dayStartMs: Long): ConnectionHealthPage {
            val calls = AgentCalls.countByConnectionSince(callsSinceDayStart, dayStartMs)
            return ConnectionHealthPage(facts.map { ConnectionHealth.build(it, calls[it.connection.id] ?: 0) })
        }

        fun toDayStartMs(nowMs: Long, zone: ZoneId): Long =
            Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
    }
}
