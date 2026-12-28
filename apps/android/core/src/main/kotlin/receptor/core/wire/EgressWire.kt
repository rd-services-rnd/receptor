package receptor.core.wire

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import receptor.core.ReceptorJson
import receptor.core.audit.NetBlockedDetail
import receptor.core.audit.NetReachedHost
import receptor.core.net.EgressBlockReason
import receptor.core.net.SitePattern
import receptor.core.net.SitePatternResult
import receptor.core.policy.InternetAccess
import receptor.core.sandbox.SandboxSlot

enum class EgressAskOutcome(val key: String) {
    ALLOWED("allowed"),
    BLOCKED_LIST("blocked_list"),
    DECLINED("declined"),
    NO_ANSWER("no_answer"),
    PAUSED("paused"),
    UNAVAILABLE("unavailable"),
    ;

    val isMiss: Boolean get() = this == DECLINED || this == NO_ANSWER

    fun toBlockReason(): EgressBlockReason? = when (this) {
        ALLOWED -> null
        BLOCKED_LIST -> EgressBlockReason.ON_BLOCKED_LIST
        DECLINED -> EgressBlockReason.DECLINED
        NO_ANSWER -> EgressBlockReason.NO_ANSWER
        PAUSED -> EgressBlockReason.PAUSED
        UNAVAILABLE -> EgressBlockReason.NOT_ALLOWED
    }

    companion object {
        fun find(key: String?): EgressAskOutcome? = entries.firstOrNull { it.key == key }
    }
}

@Serializable
data class EgressPolicyReply(
    val internet: String,
    val allowed: List<String> = emptyList(),
    val blocked: List<String> = emptyList(),
    val assignment: String? = null,
    val owner: String = "",
) {
    fun toWire(): JsonObject = ReceptorJson.encodeToJsonElement(serializer(), this).jsonObject

    fun toAccess(): InternetAccess = InternetAccess.find(internet) ?: InternetAccess.OFF

    fun toAllowedPatterns(): List<SitePattern> = allowed.mapNotNull { (SitePattern.parse(it) as? SitePatternResult.Valid)?.pattern }

    fun toBlockedPatterns(): List<SitePattern> = blocked.mapNotNull { (SitePattern.parse(it) as? SitePatternResult.Valid)?.pattern }

    companion object {
        val CLOSED = EgressPolicyReply(InternetAccess.OFF.key)

        fun build(
            access: InternetAccess,
            allowed: List<SitePattern>,
            blocked: List<SitePattern>,
            assignment: String?,
            owner: String,
        ): EgressPolicyReply = EgressPolicyReply(
            internet = access.key,
            allowed = allowed.map { it.canonical },
            blocked = blocked.map { it.canonical },
            assignment = assignment,
            owner = owner,
        )

        fun parse(element: JsonElement): EgressPolicyReply =
            ReceptorJson.decodeFromJsonElement(serializer(), element)
    }
}

@Serializable
data class EgressAskReply(val outcome: String) {
    fun toWire(): JsonObject = ReceptorJson.encodeToJsonElement(serializer(), this).jsonObject

    fun toOutcome(): EgressAskOutcome = EgressAskOutcome.find(outcome) ?: EgressAskOutcome.UNAVAILABLE

    companion object {
        fun build(outcome: EgressAskOutcome): EgressAskReply = EgressAskReply(outcome.key)

        fun parse(element: JsonElement): EgressAskReply =
            ReceptorJson.decodeFromJsonElement(serializer(), element)
    }
}

@Serializable
data class EgressReportPayload(
    val slot: String,
    val assignment: String,
    val command: String? = null,
    val reached: List<NetReachedHost> = emptyList(),
    val reachedMore: Int = 0,
    val blocked: List<NetBlockedDetail> = emptyList(),
) {
    fun toWire(): JsonObject = ReceptorJson.encodeToJsonElement(serializer(), this).jsonObject

    companion object {
        fun parse(params: JsonObject): Pair<SandboxSlot, EgressReportPayload> {
            val payload = ReceptorJson.decodeFromJsonElement(serializer(), params)
            val slot = requireNotNull(SandboxSlot.findByKey(payload.slot)) { "egress.report needs a sandbox slot" }
            require(payload.assignment.isNotBlank()) { "egress.report needs an assignment" }
            return slot to payload
        }
    }
}

object EgressWireFields {
    const val SLOT = "slot"
    const val UID = "uid"
    const val HOST = "host"
    const val PORT = "port"
    const val COMMAND = "command"
    const val CALL = "call"

    fun parseSlot(params: JsonObject, method: String): SandboxSlot {
        val key = (params[SLOT] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
        return requireNotNull(key?.let(SandboxSlot::findByKey)) { "$method needs a sandbox slot" }
    }

    fun parseUid(params: JsonObject, method: String): Int {
        val raw = (params[UID] as? JsonPrimitive)?.contentOrNull
        return requireNotNull(raw?.toIntOrNull()?.takeIf { it >= 0 }) { "$method needs a caller uid" }
    }

    fun parsePort(params: JsonObject, method: String): Int {
        val raw = (params[PORT] as? JsonPrimitive)?.contentOrNull
        return requireNotNull(raw?.toIntOrNull()?.takeIf { it in SitePattern.MIN_PORT..SitePattern.MAX_PORT }) {
            "$method needs a valid port"
        }
    }
}
