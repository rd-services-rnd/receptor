package receptor.core.gateway

import receptor.core.findWholeNumber
import receptor.core.findText
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class GatewayUsageLimit(val limit: Limit, val used: Long, val allowed: Long, val resetsInSeconds: Long) {
    enum class Limit(val wireName: String) {
        REQUESTS_PER_DAY("requests-per-day"),
        BYTES_PER_MONTH("bytes-per-month"),
        ;

        companion object {
            fun find(wireName: String?): Limit? = entries.firstOrNull { it.wireName == wireName }
        }
    }

    fun toWire(): JsonObject = buildJsonObject {
        put(LIMIT, limit.wireName)
        put(USED, used)
        put(ALLOWED, allowed)
        put(RESETS_IN_SECONDS, resetsInSeconds)
    }

    companion object {
        private const val LIMIT = "limit"
        private const val USED = "used"
        private const val ALLOWED = "allowed"
        private const val RESETS_IN_SECONDS = "resetsInSeconds"

        fun parse(fields: JsonObject): GatewayUsageLimit? {
            val limit = Limit.find(fields.findText(LIMIT)) ?: return null
            return GatewayUsageLimit(
                limit,
                fields.findCount(USED) ?: return null,
                fields.findCount(ALLOWED) ?: return null,
                fields.findCount(RESETS_IN_SECONDS) ?: return null,
            )
        }

        private fun JsonObject.findCount(key: String): Long? = findWholeNumber(key)?.takeIf { it >= 0 }
    }
}
