package receptor.core.wire

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.modules.ModuleJson
import receptor.core.modules.ModuleProtocol
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxSlot
import receptor.core.wire.EgressWireFields.CALL
import receptor.core.wire.EgressWireFields.COMMAND
import receptor.core.wire.EgressWireFields.HOST
import receptor.core.wire.EgressWireFields.PORT
import receptor.core.wire.EgressWireFields.SLOT
import receptor.core.wire.EgressWireFields.UID

enum class EgressHostCall(val code: Int, val key: String) {
    POLICY(1, "policy"),
    ASK(2, "ask"),
    REPORT(3, "report"),
    ;

    companion object {
        const val DESCRIPTOR = "app.receptor.IEgressHostCallback"
        fun find(code: Int) = entries.firstOrNull { it.code == code }
    }
}

data class EgressLease(val slot: SandboxSlot, val assignment: String) {
    init {
        require(!slot.hasInternet && assignment.isNotBlank())
    }

    fun toCloseJson(): String = buildJsonObject {
        put(SLOT, slot.key)
        put(ASSIGNMENT, assignment)
    }.toString()

    fun matches(value: SandboxAssignment): Boolean = slot == value.slot && assignment == value.id

    companion object {
        const val ASSIGNMENT = "assignment"

        fun toOpenJson(value: SandboxAssignment): String = buildJsonObject {
            put(SLOT, value.slot.key)
            put(UID, value.uid)
            put(ASSIGNMENT, value.id)
        }.toString()

        fun parseOpen(json: String): SandboxAssignment {
            val fields = parseRequest(json)
            require(fields.keys == setOf(SLOT, UID, ASSIGNMENT))
            val lease = parseLease(fields)
            require((fields[UID] as? JsonPrimitive)?.isString == false)
            return SandboxAssignment(lease.slot, EgressWireFields.parseUid(fields, "egress"), lease.assignment)
        }

        fun parseClose(json: String): EgressLease {
            val fields = parseRequest(json)
            require(fields.keys == setOf(SLOT, ASSIGNMENT))
            return parseLease(fields)
        }

        private fun parseLease(fields: JsonObject): EgressLease {
            val id = requireNotNull(fields[ASSIGNMENT] as? JsonPrimitive)
            require(id.isString)
            return EgressLease(EgressWireFields.parseSlot(fields, "egress"), id.content)
        }

        fun toAskJson(request: BrokerRequest.EgressAsk): String =
            JsonObject(request.toWire() - SLOT - UID).toString()

        fun parseAsk(json: String, value: SandboxAssignment): BrokerRequest.EgressAsk {
            val fields = parseRequest(json)
            require(fields.keys.all { it in setOf(HOST, PORT, COMMAND, CALL) })
            require(fields.all { (key, field) -> field is JsonPrimitive && field.isString == (key != PORT) })
            val scoped = buildJsonObject {
                fields.forEach { (key, field) -> put(key, field) }
                put(SLOT, value.slot.key)
                put(UID, value.uid)
            }
            return BrokerRequest.parse(BrokerMethod.EGRESS_ASK.key, scoped) as BrokerRequest.EgressAsk
        }

        fun parseReport(json: String, value: SandboxAssignment): BrokerRequest.EgressReport {
            val (slot, payload) = EgressReportPayload.parse(parseRequest(json))
            require(slot == value.slot && payload.assignment == value.id)
            return BrokerRequest.EgressReport(slot, payload)
        }

        fun parseRequest(json: String): JsonObject = ModuleJson.parseMessage(json, ModuleProtocol.REQUEST_MAX_BYTES)
        fun parseReply(json: String): JsonObject = ModuleJson.parseMessage(json, ModuleProtocol.REPLY_MAX_BYTES)
    }
}
