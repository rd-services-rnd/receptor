package receptor.core.wire

import receptor.core.files.DeviceTransfer
import receptor.core.audit.ActivityPageRequest
import receptor.core.gateway.DeviceSet
import receptor.core.gateway.GatewayLinkCode
import receptor.core.gateway.GatewayUsageLimit
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import receptor.core.auth.CallGrants
import receptor.core.auth.SignInSource
import receptor.core.sandbox.SandboxSlot
import receptor.core.remote.RelayPhoneId
import receptor.core.remote.SignedNarrowing
import receptor.core.update.UpdateFeedResult

sealed interface BrokerRequest {
    class Register(val metadata: JsonObject, val source: SignInSource) : BrokerRequest
    class Authorize(val params: Map<String, String>, val clientMetadata: JsonObject?, val issuer: String, val resource: String, val source: SignInSource) : BrokerRequest
    class Poll(val pendingId: String, val issuer: String?) : BrokerRequest
    class Token(val form: Map<String, String>, val basic: Pair<String, String>?, val resource: String) : BrokerRequest
    data object Available : BrokerRequest
    class Waiting(val connection: String, val callId: String? = null) : BrokerRequest
    class Summary(val call: String) : BrokerRequest
    data object GatewaySupport : BrokerRequest
    data object ApprovalSupport : BrokerRequest
    class GatewayReads(val grant: String, val source: DeviceSet.Handle?, val proof: DeviceTransfer.Proof? = null) : BrokerRequest {
        fun toWire() = JsonObject(buildMap {
            put(GRANT, JsonPrimitive(grant))
            source?.let { put(DeviceSet.READ_ON, JsonPrimitive(it.value)) }
            proof?.let { put(DeviceTransfer.PROOF, JsonPrimitive(it.value)) }
        })
    }

    class Check(val token: String, val resource: String, val isDirect: Boolean = false) : BrokerRequest
    class Audit(val grant: String?, val tool: String, val detail: String, val outcome: String) : BrokerRequest
    class Share(val token: String, val claim: Boolean) : BrokerRequest {
        fun toWire(): JsonObject = LinkClaimWire.buildParams(token, claim)

        companion object {
            fun buildPeek(token: String) = Share(token, claim = false)
            fun buildClaim(token: String) = Share(token, claim = true)
        }
    }

    class Upload(val token: String, val claim: Boolean) : BrokerRequest {
        fun toWire(): JsonObject = LinkClaimWire.buildParams(token, claim)

        companion object {
            fun buildPeek(token: String) = Upload(token, claim = false)
            fun buildClaim(token: String) = Upload(token, claim = true)
        }
    }

    class Uploaded(val token: String, val path: String?, val bytes: String?) : BrokerRequest
    class NextTrigger(val timeoutMs: Long) : BrokerRequest {
        fun toWire(): JsonObject = JsonObject(mapOf(TIMEOUT_KEY to JsonPrimitive(timeoutMs.toString())))

        companion object {
            const val TIMEOUT_KEY = "timeout_ms"
            const val DEFAULT_TIMEOUT_MS = 50_000L
        }
    }

    class TriggerResult(val runId: String, val detail: String?, val outcome: String) : BrokerRequest {
        fun toWire(): JsonObject = JsonObject(buildMap {
            put(RUN_ID, JsonPrimitive(runId))
            detail?.let { put(DETAIL, JsonPrimitive(it)) }
            put(OUTCOME, JsonPrimitive(outcome))
        })

        companion object {
            const val RUN_ID = "run_id"
            const val DETAIL = "detail"
            const val OUTCOME = "outcome"
        }
    }

    class Heartbeat(val report: RuntimeHeartbeat) : BrokerRequest

    class EndGrant(val grant: String) : BrokerRequest {
        fun toWire(): JsonObject = JsonObject(mapOf(GRANT to JsonPrimitive(grant)))
    }

    class CreateGrant(val connectionGrant: String, val lifetimeMs: Long) : BrokerRequest {
        fun toWire(): JsonObject = JsonObject(mapOf(
            CONNECTION_GRANT to JsonPrimitive(connectionGrant),
            LIFETIME_KEY to JsonPrimitive(lifetimeMs.toString()),
        ))

        companion object {
            const val CONNECTION_GRANT = "connection_grant"
        }
    }

    class ExtendGrant(val grant: String, val lifetimeMs: Long) : BrokerRequest {
        fun toWire(): JsonObject = JsonObject(mapOf(GRANT to JsonPrimitive(grant), LIFETIME_KEY to JsonPrimitive(lifetimeMs.toString())))
    }

    class UsageLimit(val limit: GatewayUsageLimit) : BrokerRequest
    class LinkCode(val code: GatewayLinkCode) : BrokerRequest
    class Activity(val page: ActivityPageRequest) : BrokerRequest
    data object ConnectionHealthRead : BrokerRequest
    class Narrow(val phoneId: RelayPhoneId, val signed: SignedNarrowing) : BrokerRequest {
        fun toWire(): JsonObject = JsonObject(mapOf(PHONE to JsonPrimitive(phoneId.value), NARROWING to signed.toWire()))

        companion object {
            const val PHONE = "phone"
            const val NARROWING = "narrowing"
        }
    }

    class UpdateFeed(val result: UpdateFeedResult) : BrokerRequest

    class EgressPolicy(val slot: SandboxSlot, val uid: Int) : BrokerRequest {
        fun toWire(): JsonObject = JsonObject(mapOf(
            EgressWireFields.SLOT to JsonPrimitive(slot.key),
            EgressWireFields.UID to JsonPrimitive(uid),
        ))
    }

    class EgressAsk(
        val slot: SandboxSlot,
        val uid: Int,
        val host: String,
        val port: Int,
        val command: String?,
        val callId: String? = null,
    ) : BrokerRequest {
        fun toWire(): JsonObject = JsonObject(buildMap {
            put(EgressWireFields.SLOT, JsonPrimitive(slot.key))
            put(EgressWireFields.UID, JsonPrimitive(uid))
            put(EgressWireFields.HOST, JsonPrimitive(host))
            put(EgressWireFields.PORT, JsonPrimitive(port))
            command?.let { put(EgressWireFields.COMMAND, JsonPrimitive(it)) }
            callId?.takeIf(String::isNotBlank)?.let { put(EgressWireFields.CALL, JsonPrimitive(it)) }
        })
    }

    class EgressReport(val slot: SandboxSlot, val payload: EgressReportPayload) : BrokerRequest {
        fun toWire(): JsonObject = payload.toWire()
    }

    companion object {
        const val DIRECT = "direct"
        const val GRANT = "grant"
        const val LIFETIME_KEY = "lifetime_ms"
        private const val MIN_TRIGGER_TIMEOUT_MS = 1_000L
        private const val MAX_TRIGGER_TIMEOUT_MS = 55_000L

        private fun lifetime(raw: String?, method: String): Long =
            requireNotNull(raw?.toLongOrNull()) { "$method without a lifetime" }.coerceIn(CallGrants.MIN_LIFETIME_MS, CallGrants.MAX_LIFETIME_MS)

        fun parse(method: String, params: JsonObject, recordFailure: receptor.core.FailureRecorder = {}): BrokerRequest {
            fun str(key: String) = (params[key] as? JsonPrimitive)?.contentOrNull
            fun map(key: String) = (params[key] as? JsonObject)?.mapValues { (it.value as? JsonPrimitive)?.contentOrNull.orEmpty() }.orEmpty()
            return when (BrokerMethod.find(method)) {
                BrokerMethod.AUTH_REGISTER -> Register(params["metadata"] as? JsonObject ?: JsonObject(emptyMap()), SignInSource.parse(str("source"), recordFailure))
                BrokerMethod.AUTH_AUTHORIZE -> Authorize(map("params"), params["clientMetadata"] as? JsonObject, str("issuer")!!, str("resource")!!, SignInSource.parse(str("source"), recordFailure))
                BrokerMethod.AUTH_POLL -> Poll(str("pendingId")!!, str("issuer"))
                BrokerMethod.AUTH_TOKEN -> Token(map("form"), str("basicId")?.let { it to str("basicSecret").orEmpty() }, str("resource")!!)
                BrokerMethod.AUTH_AVAILABLE -> Available
                BrokerMethod.REQUESTS_WAITING -> Waiting(str("connection").orEmpty(), str("call")?.takeIf(String::isNotBlank))
                BrokerMethod.CALL_SUMMARY -> Summary(str("call").orEmpty())
                BrokerMethod.GATEWAY_SUPPORT -> if (str("feature") == receptor.core.gateway.GatewayApproval.HEADER) ApprovalSupport else GatewaySupport
                BrokerMethod.GATEWAY_READS -> GatewayReads(requireNotNull(str(GRANT)), params[DeviceSet.READ_ON]?.let {
                    require(it is JsonPrimitive && it.isString)
                    requireNotNull(DeviceSet.Handle.find(it.content))
                }, str(DeviceTransfer.PROOF)?.let { requireNotNull(DeviceTransfer.Proof.find(it)) })
                BrokerMethod.AUTH_CHECK -> Check(str("token")!!, str("resource")!!, params[DIRECT] == JsonPrimitive(true))
                BrokerMethod.AUDIT_RECORD -> Audit(str("grant"), str("action").orEmpty(), str("detail").orEmpty(), str("outcome") ?: "ok")
                BrokerMethod.FILES_SHARE -> Share(str(LinkClaimWire.TOKEN)!!, LinkClaimWire.parseClaim(BrokerMethod.FILES_SHARE, str(LinkClaimWire.CLAIM)))
                BrokerMethod.FILES_UPLOAD -> Upload(str(LinkClaimWire.TOKEN)!!, LinkClaimWire.parseClaim(BrokerMethod.FILES_UPLOAD, str(LinkClaimWire.CLAIM)))
                BrokerMethod.FILES_UPLOADED -> Uploaded(str("token")!!, str("path"), str("bytes"))
                BrokerMethod.TRIGGER_NEXT -> NextTrigger((str(NextTrigger.TIMEOUT_KEY)?.toLongOrNull() ?: NextTrigger.DEFAULT_TIMEOUT_MS).coerceIn(MIN_TRIGGER_TIMEOUT_MS, MAX_TRIGGER_TIMEOUT_MS))
                BrokerMethod.TRIGGER_RESULT -> TriggerResult(requireNotNull(str(TriggerResult.RUN_ID)) { "trigger.result without a run id" }, str(TriggerResult.DETAIL), str(TriggerResult.OUTCOME) ?: "ok")
                BrokerMethod.RUNTIME_HEARTBEAT -> Heartbeat(RuntimeHeartbeat.parse(params))
                BrokerMethod.GRANT_END -> EndGrant(requireNotNull(str(GRANT)) { "grant.end without grant" })
                BrokerMethod.GRANT_CREATE -> CreateGrant(
                    requireNotNull(str(CreateGrant.CONNECTION_GRANT)) { "grant.create without connection_grant" },
                    lifetime(str(LIFETIME_KEY), "grant.create"),
                )
                BrokerMethod.GRANT_EXTEND -> ExtendGrant(
                    requireNotNull(str(GRANT)) { "grant.extend without grant" },
                    lifetime(str(LIFETIME_KEY), "grant.extend"),
                )
                BrokerMethod.GATEWAY_USAGE_LIMIT -> UsageLimit(requireNotNull(GatewayUsageLimit.parse(params)) { "gateway.usage_limit without a known limit" })
                BrokerMethod.GATEWAY_LINK_CODE -> LinkCode(GatewayLinkCode.parseWire(params))
                BrokerMethod.ACTIVITY_PAGE -> Activity(ActivityPageRequest.parse(str(ActivityPageRequest.BEFORE), str(ActivityPageRequest.LIMIT)))
                BrokerMethod.CONNECTION_HEALTH -> ConnectionHealthRead
                BrokerMethod.REMOTE_NARROW -> Narrow(
                    RelayPhoneId.parse(str(Narrow.PHONE)),
                    SignedNarrowing.parse(requireNotNull(params[Narrow.NARROWING] as? JsonObject) { "remote.narrow without a narrowing" }),
                )
                BrokerMethod.UPDATE_FEED -> UpdateFeed(UpdateFeedResult.parseWire(params))
                BrokerMethod.EGRESS_POLICY -> EgressPolicy(
                    EgressWireFields.parseSlot(params, BrokerMethod.EGRESS_POLICY.key),
                    EgressWireFields.parseUid(params, BrokerMethod.EGRESS_POLICY.key),
                )
                BrokerMethod.EGRESS_ASK -> EgressAsk(
                    EgressWireFields.parseSlot(params, BrokerMethod.EGRESS_ASK.key),
                    EgressWireFields.parseUid(params, BrokerMethod.EGRESS_ASK.key),
                    requireNotNull(str(EgressWireFields.HOST)?.takeIf { it.isNotBlank() }) { "egress.ask needs a host" },
                    EgressWireFields.parsePort(params, BrokerMethod.EGRESS_ASK.key),
                    str(EgressWireFields.COMMAND),
                    str(EgressWireFields.CALL)?.takeIf(String::isNotBlank),
                )
                BrokerMethod.EGRESS_REPORT -> EgressReportPayload.parse(params).let { (slot, payload) -> EgressReport(slot, payload) }
                null -> throw IllegalArgumentException("unknown method $method")
            }
        }
    }
}
