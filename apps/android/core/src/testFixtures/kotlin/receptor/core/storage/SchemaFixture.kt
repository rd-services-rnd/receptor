package receptor.core.storage

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import receptor.core.ReceptorJson
import receptor.core.audit.AuditEntry

class SchemaFixture(val version: Int, val schema: List<String>, val tables: Map<String, List<Map<String, JsonPrimitive>>>) {
    fun listRows(table: String): List<Map<String, JsonPrimitive>> = tables[table].orEmpty()

    fun listAuditEntries(): List<AuditEntry> = listRows(AUDIT_TABLE).map { row ->
        AuditEntry(
            seq = row.getValue("seq").long,
            ts = row.getValue("ts").long,
            actor = row.getValue("actor").content,
            action = row.getValue("action").content,
            detail = row.getValue("detail").content,
            outcome = row.getValue("outcome").content,
            prev = row.getValue("prev").content,
            hash = row.getValue("hash").content,
        )
    }

    companion object {
        const val FOLDER = "schema-fixtures"
        private const val AUDIT_TABLE = "audit"

        fun toFileName(version: Int): String = "broker-$version.json"

        fun parse(text: String): SchemaFixture {
            val root = ReceptorJson.parseToJsonElement(text).jsonObject
            return SchemaFixture(
                version = root.getValue("version").jsonPrimitive.int,
                schema = root.getValue("schema").jsonArray.map { it.jsonPrimitive.content },
                tables = root.getValue("tables").jsonObject.mapValues { (_, rows) -> rows.jsonArray.map(::toRow) },
            )
        }

        private fun toRow(row: JsonElement): Map<String, JsonPrimitive> = row.jsonObject.mapValues { (_, value) -> toColumnValue(value) }

        private fun toColumnValue(value: JsonElement): JsonPrimitive = when (value) {
            is JsonObject, is JsonArray -> JsonPrimitive(value.toString())
            JsonNull -> JsonNull
            is JsonPrimitive -> value
        }
    }
}
