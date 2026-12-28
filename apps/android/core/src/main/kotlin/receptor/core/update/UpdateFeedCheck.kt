package receptor.core.update

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.FailureRecorder
import receptor.core.ReceptorJson
import receptor.core.catchAndRecordFailure
import receptor.core.findWholeNumber

data class UpdateFeedCheck(val result: UpdateFeedResult, val checkedAtMs: Long) {
    fun toStored(): String = buildJsonObject {
        put(CHECKED_AT, checkedAtMs)
        put(RESULT, result.toWire())
    }.toString()

    companion object {
        private const val CHECKED_AT = "checked_at"
        private const val RESULT = "result"

        fun parseStored(stored: String?, recordFailure: FailureRecorder): UpdateFeedCheck? {
            if (stored == null) return null
            return recordFailure.catchAndRecordFailure("Stored update feed check parsing failed") {
                val fields = ReceptorJson.parseToJsonElement(stored) as JsonObject
                UpdateFeedCheck(
                    UpdateFeedResult.parseWire(requireNotNull(fields[RESULT] as? JsonObject) { "stored update feed check without its result" }),
                    requireNotNull(fields.findWholeNumber(CHECKED_AT)) { "stored update feed check without its time" },
                )
            }.getOrNull()
        }
    }
}
