package receptor.core.gateway

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.auth.AuthorizeReply
import receptor.core.auth.MatchNumber

sealed class ApprovalReply(val status: Status) {
    enum class Status(val wireName: String, val httpStatus: Int) {
        WAITING("waiting", 200),
        ANSWERED("answered", 200),
        REFUSED("refused", 400),
    }

    enum class Field(val wireName: String) {
        ID("id"),
        MATCH_NUMBER("matchNumber"),
        LOCATION("location"),
        REASON("reason"),
    }

    data class Waiting(val id: String, val matchNumber: String?) : ApprovalReply(Status.WAITING)

    data class Answered(val location: String) : ApprovalReply(Status.ANSWERED)

    data class Refused(val reason: String?) : ApprovalReply(Status.REFUSED)

    fun toJson(): JsonObject {
        val fields = when (this) {
            is Waiting -> mapOf(Field.ID to id, Field.MATCH_NUMBER to matchNumber)
            is Answered -> mapOf(Field.LOCATION to location)
            is Refused -> mapOf(Field.REASON to reason)
        }
        val present = fields.entries.mapNotNull { (field, value) -> value?.let { field.wireName to JsonPrimitive(it) } }
        return JsonObject(mapOf(STATUS_FIELD to JsonPrimitive(status.wireName)) + present)
    }

    companion object {
        const val STATUS_FIELD = "status"
        const val MEDIA_TYPE = "application/json"

        fun isNamedIn(accept: String?): Boolean =
            accept.orEmpty().split(',').any { it.substringBefore(';').trim().equals(MEDIA_TYPE, ignoreCase = true) }

        fun build(reply: AuthorizeReply): ApprovalReply = when (reply.kind) {
            "redirect" -> Answered(reply.redirect!!)
            "pending" -> Waiting(reply.pendingId!!, reply.matchNumber?.takeIf(MatchNumber::isShowable))
            else -> Refused(reply.refusal)
        }
    }
}
