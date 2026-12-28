package receptor.core.gateway

import kotlinx.serialization.json.JsonObject
import receptor.core.FailureRecorder
import receptor.core.ReceptorJson
import receptor.core.catchAndRecordFailure
import receptor.core.auth.ClientName
import receptor.core.findText
import receptor.core.findWholeNumber

class GatewayApproval private constructor(val id: String, val name: String, val ttlMs: Long, val connectionRef: String?) {
    companion object {
        const val HEADER = "x-receptor-approval"

        fun parse(raw: String, recordFailure: FailureRecorder): GatewayApproval? {
            val fields = recordFailure.catchAndRecordFailure("Invalid gateway approval") {
                ReceptorJson.parseToJsonElement(raw) as? JsonObject
            }.getOrNull() ?: return null
            val id = fields.findText("id")?.takeIf(GatewayRequestId::isWellFormed) ?: return null
            val name = fields.findText("name")?.takeIf { it.length <= PhoneSocketHeaders.DEVICE_NAME_MAX_CHARS && ClientName.parse(it) == it } ?: return null
            val ttl = fields.findWholeNumber("ttlMs") ?: return null
            val ref = if ("connectionRef" in fields) {
                receptor.core.remote.ConnectionRef.find(fields.findText("connectionRef"))?.value ?: return null
            } else null
            return GatewayApproval(id, name, ttl, ref)
        }
    }
}
