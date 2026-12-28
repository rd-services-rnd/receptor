package receptor.core.audit

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

sealed interface ActivityCursor {
    data object Newest : ActivityCursor
    data class Before(val seq: Long) : ActivityCursor
}

data class ActivityPageRequest(val cursor: ActivityCursor, val limit: Int) {
    fun toWire(): JsonObject = JsonObject(
        buildMap {
            put(LIMIT, JsonPrimitive(limit.toString()))
            if (cursor is ActivityCursor.Before) put(BEFORE, JsonPrimitive(cursor.seq.toString()))
        },
    )

    companion object {
        const val BEFORE = "before"
        const val LIMIT = "limit"
        const val DEFAULT_LIMIT = 50
        const val MAX_LIMIT = 200
        private val DIGITS = Regex("[0-9]{1,18}")

        fun parse(before: String?, limit: String?): ActivityPageRequest = ActivityPageRequest(parseCursor(before), parseLimit(limit))

        private fun parseCursor(before: String?): ActivityCursor {
            if (before == null) return ActivityCursor.Newest
            val seq = before.takeIf(DIGITS::matches)?.toLong()
            require(seq != null && seq > 0) { "activity page with an unreadable cursor" }
            return ActivityCursor.Before(seq)
        }

        private fun parseLimit(limit: String?): Int {
            if (limit == null) return DEFAULT_LIMIT
            val count = limit.takeIf(DIGITS::matches)?.toLong()
            require(count != null && count in 1..MAX_LIMIT.toLong()) { "activity page with an unreadable limit" }
            return count.toInt()
        }
    }
}
