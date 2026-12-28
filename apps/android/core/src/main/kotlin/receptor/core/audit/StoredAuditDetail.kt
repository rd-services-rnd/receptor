package receptor.core.audit

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.ReceptorJson

sealed interface StoredAuditDetail {
    data object Plain : StoredAuditDetail
    data object Invalid : StoredAuditDetail
    data class Fields(val values: JsonObject) : StoredAuditDetail

    fun findPrimitiveContent(key: String): String? = when (this) {
        Plain, Invalid -> null
        is Fields -> (values[key] as? JsonPrimitive)?.content
    }

    companion object {
        fun parse(stored: String, recordInputFailure: (String) -> Unit): StoredAuditDetail {
            if (!stored.startsWith("{")) return Plain
            return runCatching { Fields(ReceptorJson.parseToJsonElement(stored) as JsonObject) }.getOrElse {
                recordInputFailure("Invalid stored audit detail")
                Invalid
            }
        }
    }
}
