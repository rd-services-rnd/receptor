package receptor.server.broker

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.Clock
import receptor.core.FailureRecorder
import receptor.core.ReceptorJson
import receptor.core.audit.ActivityPage
import receptor.core.audit.ActivityPageRequest
import receptor.core.auth.AuthReply
import receptor.core.auth.Authority
import receptor.core.auth.AuthorizeReply
import receptor.core.auth.SignInSource
import receptor.core.catchAndRecordFailure
import receptor.core.catchAndRecordFailureRethrowingCancellation
import receptor.core.connection.ConnectionHealthPage
import receptor.core.gateway.DeviceSet
import receptor.core.wire.GatewayReads
import receptor.core.gateway.GatewayUsageLimit
import receptor.core.mcp.Principal
import receptor.core.mcp.ToolName
import receptor.core.prefs.OwnerName
import receptor.core.remote.NarrowResult
import receptor.core.sha256Hex
import receptor.core.wire.BrokerMethod
import receptor.core.wire.BrokerRequest
import receptor.core.wire.CallGrantReply
import receptor.core.wire.ToolRecordReply
import receptor.core.wire.WaitingReply
import receptor.server.mcp.CallGrantIssuer
import receptor.server.mcp.CallSummary
import receptor.server.mcp.ToolAdmission
import receptor.server.mcp.ToolAudit
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

class BrokerCalls(
    private val transport: BrokerTransport,
    private val recordFailure: FailureRecorder,
    private val clock: Clock = Clock(System::currentTimeMillis),
    override val sessionPhotos: receptor.server.mcp.SessionPhotoViewer? = null,
) : Authority, ToolAudit, CallGrantIssuer {
    private class Cached(val principal: Principal?, val atMs: Long)
    private val checks = ConcurrentHashMap<String, Cached>()

    override suspend fun register(metadata: JsonObject, source: SignInSource): AuthReply =
        ReceptorJson.decodeFromJsonElement(AuthReply.serializer(), transport.rpc(BrokerMethod.AUTH_REGISTER, buildJsonObject {
            put("metadata", metadata)
            put("source", source.value)
        }))

    override suspend fun authorize(params: Map<String, String>, clientMetadata: JsonObject?, issuer: String, resource: String, source: SignInSource): AuthorizeReply =
        ReceptorJson.decodeFromJsonElement(AuthorizeReply.serializer(), transport.rpc(BrokerMethod.AUTH_AUTHORIZE, buildJsonObject {
            put("params", JsonObject(params.mapValues { JsonPrimitive(it.value) }))
            clientMetadata?.let { put("clientMetadata", it) }
            put("issuer", issuer)
            put("resource", resource)
            put("source", source.value)
        }))

    override suspend fun poll(pendingId: String, issuer: String?): AuthorizeReply =
        ReceptorJson.decodeFromJsonElement(AuthorizeReply.serializer(), transport.rpc(BrokerMethod.AUTH_POLL, buildJsonObject {
            put("pendingId", pendingId)
            issuer?.let { put("issuer", it) }
        }))

    override suspend fun token(form: Map<String, String>, basic: Pair<String, String>?, resource: String): AuthReply =
        ReceptorJson.decodeFromJsonElement(AuthReply.serializer(), transport.rpc(BrokerMethod.AUTH_TOKEN, buildJsonObject {
            put("form", JsonObject(form.mapValues { JsonPrimitive(it.value) }))
            basic?.let { put("basicId", it.first); put("basicSecret", it.second) }
            put("resource", resource)
        }))

    override suspend fun check(accessToken: String, resource: String): Principal? {
        val key = sha256Hex("$resource $accessToken")
        val now = clock.now()
        checks[key]?.let { if (now - it.atMs < CHECK_CACHE_MS && it.principal != null) return it.principal }
        val principal = checkLive(accessToken, resource)
        if (checks.size > MAX_CACHED_CHECKS) checks.clear()
        checks[key] = Cached(principal, now)
        return principal
    }

    override suspend fun checkDirect(accessToken: String, resource: String) = checkLive(accessToken, resource, isDirect = true)

    private suspend fun checkLive(accessToken: String, resource: String, isDirect: Boolean = false): Principal? {
        val r = transport.rpc(BrokerMethod.AUTH_CHECK, buildJsonObject {
            put("token", accessToken)
            put("resource", resource)
            if (isDirect) put(BrokerRequest.DIRECT, true)
        })
        return if (r is JsonNull) null else ReceptorJson.decodeFromJsonElement(Principal.serializer(), r)
    }

    suspend fun supportsNamedApprovals(): Boolean =
        recordFailure.catchAndRecordFailureRethrowingCancellation("Broker approval check failed") {
            val feature = receptor.core.gateway.GatewayApproval.HEADER
            transport.rpc(BrokerMethod.GATEWAY_SUPPORT, buildJsonObject { put("feature", feature) }) == JsonPrimitive(feature)
        }.getOrDefault(false)

    suspend fun supportsDeviceSets(): Boolean =
        recordFailure.catchAndRecordFailureRethrowingCancellation("Broker device set check failed") {
            transport.rpc(BrokerMethod.GATEWAY_SUPPORT, buildJsonObject {}) == JsonPrimitive(DeviceSet.VERSION)
        }.getOrDefault(false)

    suspend fun markSourceAndRead(request: BrokerRequest.GatewayReads): GatewayReads =
        ReceptorJson.decodeFromJsonElement(GatewayReads.serializer(), transport.rpc(BrokerMethod.GATEWAY_READS, request.toWire()))

    fun forgetChecks() = checks.clear()

    override suspend fun available(): Boolean =
        recordFailure.catchAndRecordFailure("Broker availability check failed") {
            val reply = transport.rpc(BrokerMethod.AUTH_AVAILABLE, buildJsonObject {}) as? JsonPrimitive
            requireNotNull(reply?.takeUnless { it.isString }?.booleanOrNull)
        }.getOrDefault(false)

    override suspend fun record(principal: Principal, tool: ToolName, detail: String, outcome: String) {
        recordBeforeRunning(principal, tool, detail, outcome)
    }

    override suspend fun recordBeforeRunning(principal: Principal, tool: ToolName, detail: String, outcome: String): ToolAdmission {
        val reply = recordFailure.catchAndRecordFailure("Runtime audit recording failed") {
            transport.rpc(BrokerMethod.AUDIT_RECORD, buildJsonObject {
                put("grant", principal.grant); put("action", tool.key); put("detail", detail); put("outcome", outcome)
            }, timeoutMs = ToolRecordReply.WAIT_MS.toInt())
        }.getOrNull() ?: return ToolAdmission.NotRecorded
        return when (val parsed = ToolRecordReply.parse(reply)) {
            ToolRecordReply.Recorded -> ToolAdmission.Recorded
            is ToolRecordReply.Refused -> ToolAdmission.Refused(parsed.text)
            null -> {
                recordFailure("Runtime audit reply unreadable")
                ToolAdmission.NotRecorded
            }
        }
    }

    override suspend fun createCallGrant(principal: Principal, lifetimeMs: Long): CallGrantReply =
        CallGrantReply.parse(transport.rpc(BrokerMethod.GRANT_CREATE, BrokerRequest.CreateGrant(principal.grant, lifetimeMs).toWire()))
            ?: throw IOException("unreadable call grant reply")

    override suspend fun extendCallGrant(grant: String, lifetimeMs: Long) {
        transport.rpc(BrokerMethod.GRANT_EXTEND, BrokerRequest.ExtendGrant(grant, lifetimeMs).toWire())
    }

    override suspend fun deleteCallGrant(grant: String) {
        transport.rpc(BrokerMethod.GRANT_END, BrokerRequest.EndGrant(grant).toWire())
    }

    override suspend fun callSummary(callId: String): CallSummary? = recordFailure.catchAndRecordFailure("Broker call summary lookup failed") {
        val r = transport.rpc(BrokerMethod.CALL_SUMMARY, buildJsonObject { put("call", callId) }) as? JsonObject ?: return null
        val steps = (r["steps"] as? JsonArray).orEmpty().map { e ->
            val o = e as JsonObject
            CallSummary.Step(
                ok = (o["ok"] as JsonPrimitive).content == "true",
                command = (o["command"] as JsonPrimitive).content,
                reason = (o["reason"] as? JsonPrimitive)?.content,
            )
        }
        CallSummary(steps, (r["asked"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 0, (r["owner"] as? JsonPrimitive)?.content ?: OwnerName.DEFAULT)
    }.getOrNull()

    override suspend fun waiting(connectionId: String, callId: String?): String? = recordFailure.catchAndRecordFailureRethrowingCancellation("Broker waiting request lookup failed") {
        WaitingReply.parse(transport.rpc(BrokerMethod.REQUESTS_WAITING, buildJsonObject {
            put("connection", connectionId)
            callId?.takeIf(String::isNotBlank)?.let { put("call", it) }
        }))
    }.getOrNull()

    suspend fun reportUsageLimit(limit: GatewayUsageLimit) {
        transport.rpc(BrokerMethod.GATEWAY_USAGE_LIMIT, limit.toWire())
    }

    suspend fun readActivityPage(request: ActivityPageRequest): ActivityPage =
        ReceptorJson.decodeFromJsonElement(ActivityPage.serializer(), transport.rpc(BrokerMethod.ACTIVITY_PAGE, request.toWire()))

    suspend fun readConnectionHealth(): ConnectionHealthPage =
        ConnectionHealthPage.parse(transport.rpc(BrokerMethod.CONNECTION_HEALTH, JsonObject(emptyMap())))

    suspend fun applyNarrowing(request: BrokerRequest.Narrow): NarrowResult =
        NarrowResult.parseWire(requireNotNull(transport.rpc(BrokerMethod.REMOTE_NARROW, request.toWire()) as? JsonObject) { "remote.narrow reply is not an object" })

    companion object {
        const val CHECK_CACHE_MS = 10_000L
        private const val MAX_CACHED_CHECKS = 100
    }
}
