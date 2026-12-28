package receptor.core.update

import receptor.core.findText
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.FailureRecorder
import receptor.core.ReceptorJson
import receptor.core.catchAndRecordFailure

sealed interface UpdateFeedResult {
    val wireResult: String

    data class Found(val entry: UpdateFeedEntry) : UpdateFeedResult {
        override val wireResult get() = FOUND
    }

    data object NoFeed : UpdateFeedResult {
        override val wireResult get() = NO_FEED
    }

    data object Refused : UpdateFeedResult {
        override val wireResult get() = REFUSED
    }

    data object Failed : UpdateFeedResult {
        override val wireResult get() = FAILED
    }

    fun toWire(): JsonObject = buildJsonObject {
        put(RESULT, wireResult)
        if (this@UpdateFeedResult is Found) put(FEED, entry.toJson())
    }

    companion object {
        const val LATEST_PATH = "/v1/updates/latest"
        const val NO_FEED_ERROR = "no_feed"
        private const val FOUND = "found"
        private const val NO_FEED = "no_feed"
        private const val REFUSED = "refused"
        private const val FAILED = "failed"
        private const val RESULT = "result"
        private const val FEED = "feed"
        private const val ERROR = "error"
        private const val HTTP_OK = 200
        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_NOT_FOUND = 404

        fun parseReply(status: Int, body: String, recordFailure: FailureRecorder): UpdateFeedResult = when (status) {
            HTTP_OK -> recordFailure.findFound(recordFailure.findObject(body)) ?: Failed
            HTTP_UNAUTHORIZED -> Refused
            HTTP_NOT_FOUND -> if (recordFailure.findObject(body)?.findText(ERROR) == NO_FEED_ERROR) NoFeed else Failed
            else -> Failed
        }

        fun parseWire(fields: JsonObject): UpdateFeedResult = when (fields.findText(RESULT)) {
            FOUND -> Found(UpdateFeedEntry.parse(requireNotNull(fields[FEED] as? JsonObject) { "update feed result without its entry" }))
            NO_FEED -> NoFeed
            REFUSED -> Refused
            FAILED -> Failed
            else -> throw IllegalArgumentException("unknown update feed result")
        }

        private fun FailureRecorder.findFound(fields: JsonObject?): Found? = fields?.let {
            catchAndRecordFailure("Update feed entry parsing failed") { Found(UpdateFeedEntry.parse(it)) }.getOrNull()
        }

        private fun FailureRecorder.findObject(body: String): JsonObject? =
            catchAndRecordFailure("Update feed reply parsing failed") { ReceptorJson.parseToJsonElement(body) as? JsonObject }.getOrNull()
    }
}
