package receptor.server.broker

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.Clock
import receptor.core.ReceptorJson
import receptor.core.audit.ActivityCursor
import receptor.core.audit.ActivityPage
import receptor.core.audit.ActivityPageRequest
import receptor.core.audit.SyncedEntry
import receptor.core.auth.AuthReply
import receptor.core.auth.AuthorizeReply
import receptor.core.auth.SignInSource
import receptor.core.connection.ConnectionHealthPage
import receptor.core.gateway.GatewayUsageLimit
import receptor.core.mcp.Principal
import receptor.core.mcp.ToolName
import receptor.core.remote.NarrowResult
import receptor.core.remote.RelayPhoneId
import receptor.core.remote.RemoteNarrowing
import receptor.core.remote.SignedNarrowing
import receptor.core.sandbox.SandboxSlot
import receptor.core.wire.BrokerMethod
import receptor.core.wire.BrokerRequest
import receptor.core.wire.CallGrantReply
import receptor.core.wire.CallTarget
import receptor.core.wire.ExecMode
import receptor.core.wire.ToolRecordReply
import receptor.core.wire.WaitingReply
import receptor.server.mcp.CallSummary
import receptor.server.mcp.ToolAdmission
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BrokerCallsTest {
    @Test fun endingTheRunCancelsTheOwnerWaitCheckWithoutReportingAnError() = runTest {
        handler = { _, _, _ -> throw CancellationException() }
        assertFailsWith<CancellationException> { calls.waiting("connection", "call") }
        assertTrue(failures.isEmpty())
    }

    private data class SentRpc(val method: BrokerMethod, val params: JsonObject, val timeoutMs: Int)

    private val sent = mutableListOf<SentRpc>()
    private val failures = mutableListOf<String>()
    private var nowMs = 1_000L
    private var handler: (BrokerMethod, JsonObject, Int) -> JsonElement = { _, _, _ -> JsonNull }
    private val calls = BrokerCalls(
        transport = BrokerTransport { method, params, timeoutMs ->
            sent += SentRpc(method, params, timeoutMs)
            handler(method, params, timeoutMs)
        },
        recordFailure = failures::add,
        clock = Clock { nowMs },
    )
    private val principal = Principal("conn-1", "client-1", "Claude", "grant-1", ExecMode.RECEPTOR)

    @Test fun `direct checks always reach the broker and cannot populate the private cache`() = runTest {
        val resource = "https://phone.example/mcp"
        handler = { method, params, _ ->
            val request = BrokerRequest.parse(method.key, params) as BrokerRequest.Check
            if (request.isDirect && sent.size == 1) ReceptorJson.encodeToJsonElement(Principal.serializer(), principal) else JsonNull
        }
        assertEquals(principal, calls.checkDirect("token", resource))
        assertNull(calls.check("token", resource))
        assertNull(calls.checkDirect("token", resource))
        assertEquals(listOf(JsonPrimitive(true), null, JsonPrimitive(true)), sent.map { it.params["direct"] })
    }

    @Test fun `public sign-in source reaches the broker independently of OAuth parameters`() = runTest {
        handler = { method, params, _ ->
            val request = BrokerRequest.parse(method.key, params) as BrokerRequest.Authorize
            assertEquals(SignInSource.PUBLIC, request.source)
            ReceptorJson.encodeToJsonElement(AuthorizeReply.serializer(), AuthorizeReply("pending"))
        }
        calls.authorize(mapOf("source" to "gateway"), null, "https://phone.test", "https://phone.test/mcp", SignInSource.PUBLIC)
        assertEquals(JsonPrimitive("public"), sent.single().params["source"])
    }

    @Test fun `poll sends the listener issuer to the broker`() = runTest {
        handler = { method, params, _ ->
            val request = BrokerRequest.parse(method.key, params) as BrokerRequest.Poll
            assertEquals("https://phone.test", request.issuer)
            ReceptorJson.encodeToJsonElement(AuthorizeReply.serializer(), AuthorizeReply("pending"))
        }
        calls.poll("pending", "https://phone.test")
        assertEquals(JsonPrimitive("https://phone.test"), sent.single().params["issuer"])
    }

    @Test fun registerAuthorizePollAndTokenSendExpectedParamsAndDecodeReplies() = runTest {
        val registerReply = AuthReply(201, buildJsonObject { put("client_id", "c-1") })
        val authorizeReply = AuthorizeReply("pending", pendingId = "p-1", clientName = "Claude", matchNumber = "42")
        val pollReply = AuthorizeReply("redirect", redirect = "http://localhost/cb?code=1")
        val tokenReply = AuthReply(200, buildJsonObject { put("access_token", "at-1") })
        val metadata = buildJsonObject { put("client_name", "Claude") }
        handler = { method, _, _ ->
            when (method) {
                BrokerMethod.AUTH_REGISTER -> ReceptorJson.encodeToJsonElement(AuthReply.serializer(), registerReply)
                BrokerMethod.AUTH_AUTHORIZE -> ReceptorJson.encodeToJsonElement(AuthorizeReply.serializer(), authorizeReply)
                BrokerMethod.AUTH_POLL -> ReceptorJson.encodeToJsonElement(AuthorizeReply.serializer(), pollReply)
                BrokerMethod.AUTH_TOKEN -> ReceptorJson.encodeToJsonElement(AuthReply.serializer(), tokenReply)
                else -> error("Unexpected method: $method")
            }
        }

        assertEquals(registerReply, calls.register(metadata, SignInSource.ofPeer("127.0.0.1")))
        assertEquals(authorizeReply, calls.authorize(mapOf("state" to "s1"), metadata, "https://issuer.test", "https://issuer.test/mcp", SignInSource.GATEWAY))
        assertEquals(pollReply, calls.poll("p-1"))
        assertEquals(tokenReply, calls.token(mapOf("grant_type" to "authorization_code"), "cid" to "sec", "https://issuer.test/mcp"))

        assertEquals(
            listOf(
                SentRpc(BrokerMethod.AUTH_REGISTER, buildJsonObject { put("metadata", metadata); put("source", "peer:127.0.0.1") }, BrokerTransport.DEFAULT_TIMEOUT_MS),
                SentRpc(
                    BrokerMethod.AUTH_AUTHORIZE,
                    buildJsonObject {
                        put("params", buildJsonObject { put("state", "s1") })
                        put("clientMetadata", metadata)
                        put("issuer", "https://issuer.test")
                        put("resource", "https://issuer.test/mcp")
                        put("source", SignInSource.GATEWAY.value)
                    },
                    BrokerTransport.DEFAULT_TIMEOUT_MS,
                ),
                SentRpc(BrokerMethod.AUTH_POLL, buildJsonObject { put("pendingId", "p-1") }, BrokerTransport.DEFAULT_TIMEOUT_MS),
                SentRpc(
                    BrokerMethod.AUTH_TOKEN,
                    buildJsonObject {
                        put("form", buildJsonObject { put("grant_type", "authorization_code") })
                        put("basicId", "cid")
                        put("basicSecret", "sec")
                        put("resource", "https://issuer.test/mcp")
                    },
                    BrokerTransport.DEFAULT_TIMEOUT_MS,
                ),
            ),
            sent,
        )
    }

    @Test fun checkCachesValidPrincipalsUntilExpiryOrForgetAndDoesNotCacheNull() = runTest {
        handler = { _, _, _ -> ReceptorJson.encodeToJsonElement(Principal.serializer(), principal) }

        assertEquals(principal, calls.check("tok-1", "https://issuer.test/mcp"))
        assertEquals(principal, calls.check("tok-1", "https://issuer.test/mcp"))
        assertEquals(1, sent.size)
        assertEquals(
            SentRpc(BrokerMethod.AUTH_CHECK, buildJsonObject { put("token", "tok-1"); put("resource", "https://issuer.test/mcp") }, BrokerTransport.DEFAULT_TIMEOUT_MS),
            sent.single(),
        )

        nowMs += BrokerCalls.CHECK_CACHE_MS
        assertEquals(principal, calls.check("tok-1", "https://issuer.test/mcp"))
        assertEquals(2, sent.size)

        calls.forgetChecks()
        assertEquals(principal, calls.check("tok-1", "https://issuer.test/mcp"))
        assertEquals(3, sent.size)

        handler = { _, _, _ -> JsonNull }
        calls.forgetChecks()
        assertNull(calls.check("tok-2", "https://issuer.test/mcp"))
        assertNull(calls.check("tok-2", "https://issuer.test/mcp"))
        assertEquals(5, sent.size)
    }

    @Test fun availableMapsReplyAndRecordsTransportFailure() = runTest {
        handler = { _, _, _ -> JsonPrimitive(true) }
        assertTrue(calls.available())
        assertEquals(SentRpc(BrokerMethod.AUTH_AVAILABLE, JsonObject(emptyMap()), BrokerTransport.DEFAULT_TIMEOUT_MS), sent.last())

        handler = { _, _, _ -> JsonPrimitive(false) }
        assertFalse(calls.available())

        handler = { _, _, _ -> throw IOException("down") }
        assertFalse(calls.available())
        assertEquals(listOf("Broker availability check failed"), failures)
    }

    @Test fun auditRecordHandlesRecordedRefusedUnreadableAndFailureWithWaitTimeout() = runTest {
        handler = { _, _, _ -> ToolRecordReply.Recorded.toWire() }
        assertEquals(ToolAdmission.Recorded, calls.recordBeforeRunning(principal, ToolName.EXEC, "detail", "started"))
        assertEquals(
            SentRpc(
                BrokerMethod.AUDIT_RECORD,
                buildJsonObject { put("grant", "grant-1"); put("action", "exec"); put("detail", "detail"); put("outcome", "started") },
                ToolRecordReply.WAIT_MS.toInt(),
            ),
            sent.single(),
        )

        handler = { _, _, _ -> ToolRecordReply.Refused("denied").toWire() }
        assertEquals(ToolAdmission.Refused("denied"), calls.recordBeforeRunning(principal, ToolName.VIEW, "/path", "ok"))

        handler = { _, _, _ -> JsonObject(emptyMap()) }
        assertEquals(ToolAdmission.NotRecorded, calls.recordBeforeRunning(principal, ToolName.EXEC, "detail", "started"))
        assertEquals(listOf("Runtime audit reply unreadable"), failures)

        handler = { _, _, _ -> throw IOException("unreachable") }
        assertEquals(ToolAdmission.NotRecorded, calls.recordBeforeRunning(principal, ToolName.EXEC, "detail", "started"))
        assertEquals(listOf("Runtime audit reply unreadable", "Runtime audit recording failed"), failures)
    }

    @Test fun callGrantCallsEncodeWireRequestsAndParseReplies() = runTest {
        val granted = CallGrantReply.Granted("rc_call1", CallTarget.Sandbox(SandboxSlot.OFFLINE1))
        handler = { method, _, _ ->
            when (method) {
                BrokerMethod.GRANT_CREATE -> granted.toWire()
                BrokerMethod.GRANT_EXTEND, BrokerMethod.GRANT_END -> JsonPrimitive(true)
                else -> error("Unexpected method: $method")
            }
        }

        assertEquals(granted, calls.createCallGrant(principal, 90_000L))
        calls.extendCallGrant("rc_call1", 90_000L)
        calls.deleteCallGrant("rc_call1")

        assertEquals(
            listOf(
                SentRpc(BrokerMethod.GRANT_CREATE, BrokerRequest.CreateGrant("grant-1", 90_000L).toWire(), BrokerTransport.DEFAULT_TIMEOUT_MS),
                SentRpc(BrokerMethod.GRANT_EXTEND, BrokerRequest.ExtendGrant("rc_call1", 90_000L).toWire(), BrokerTransport.DEFAULT_TIMEOUT_MS),
                SentRpc(BrokerMethod.GRANT_END, BrokerRequest.EndGrant("rc_call1").toWire(), BrokerTransport.DEFAULT_TIMEOUT_MS),
            ),
            sent,
        )

        handler = { _, _, _ -> JsonNull }
        assertFailsWith<IOException> { calls.createCallGrant(principal, 90_000L) }
    }

    @Test fun callSummaryAndWaitingParseRepliesAndOmitBlankCallId() = runTest {
        handler = { method, _, _ ->
            when (method) {
                BrokerMethod.CALL_SUMMARY -> buildJsonObject {
                    put("steps", JsonArray(listOf(buildJsonObject { put("ok", false); put("command", "sms.send"); put("reason", "denied") })))
                    put("asked", 1)
                    put("owner", "Sam")
                }
                BrokerMethod.REQUESTS_WAITING -> WaitingReply.toWire("Waiting for Sam")
                else -> error("Unexpected method: $method")
            }
        }

        val summary = calls.callSummary("call-1")
        assertEquals(CallSummary(listOf(CallSummary.Step(false, "sms.send", "denied")), 1, "Sam"), summary)
        assertEquals("Waiting for Sam", calls.waiting("conn-1", "call-1"))
        assertEquals("Waiting for Sam", calls.waiting("conn-1", "  "))
        assertEquals(
            listOf(
                SentRpc(BrokerMethod.CALL_SUMMARY, buildJsonObject { put("call", "call-1") }, BrokerTransport.DEFAULT_TIMEOUT_MS),
                SentRpc(BrokerMethod.REQUESTS_WAITING, buildJsonObject { put("connection", "conn-1"); put("call", "call-1") }, BrokerTransport.DEFAULT_TIMEOUT_MS),
                SentRpc(BrokerMethod.REQUESTS_WAITING, buildJsonObject { put("connection", "conn-1") }, BrokerTransport.DEFAULT_TIMEOUT_MS),
            ),
            sent,
        )
    }

    @Test fun gatewayCallsMapUsageActivityHealthAndNarrowing() = runTest {
        val page = ActivityPage(listOf(SyncedEntry.ActionAndTime(5, 5_000, "unlock.failed")), more = false)
        val health = ConnectionHealthPage(emptyList())
        val limit = GatewayUsageLimit(GatewayUsageLimit.Limit.REQUESTS_PER_DAY, 10, 100, 60)
        val activityRequest = ActivityPageRequest(ActivityCursor.Before(9), 20)
        val narrowRequest = BrokerRequest.Narrow(RelayPhoneId.parse("0123456789ab"), SignedNarrowing(1, RemoteNarrowing.Pause, ByteArray(64)))
        handler = { method, _, _ ->
            when (method) {
                BrokerMethod.GATEWAY_USAGE_LIMIT -> JsonPrimitive(true)
                BrokerMethod.ACTIVITY_PAGE -> ReceptorJson.encodeToJsonElement(ActivityPage.serializer(), page)
                BrokerMethod.CONNECTION_HEALTH -> health.toJson()
                BrokerMethod.REMOTE_NARROW -> NarrowResult.APPLIED.toWire()
                else -> error("Unexpected method: $method")
            }
        }

        calls.reportUsageLimit(limit)
        assertEquals(page, calls.readActivityPage(activityRequest))
        assertEquals(health, calls.readConnectionHealth())
        assertEquals(NarrowResult.APPLIED, calls.applyNarrowing(narrowRequest))

        assertEquals(
            listOf(
                SentRpc(BrokerMethod.GATEWAY_USAGE_LIMIT, limit.toWire(), BrokerTransport.DEFAULT_TIMEOUT_MS),
                SentRpc(BrokerMethod.ACTIVITY_PAGE, activityRequest.toWire(), BrokerTransport.DEFAULT_TIMEOUT_MS),
                SentRpc(BrokerMethod.CONNECTION_HEALTH, JsonObject(emptyMap()), BrokerTransport.DEFAULT_TIMEOUT_MS),
                SentRpc(BrokerMethod.REMOTE_NARROW, narrowRequest.toWire(), BrokerTransport.DEFAULT_TIMEOUT_MS),
            ),
            sent,
        )
    }

    @Test fun malformedAvailabilityRepliesFailClosedAndAreRecorded() = runTest {
        val replies = listOf(JsonObject(emptyMap()), JsonPrimitive("true"), JsonPrimitive("false"), JsonPrimitive(1), JsonNull)
        for (reply in replies) {
            handler = { _, _, _ -> reply }
            assertFalse(calls.available())
        }
        assertEquals(replies.map { "Broker availability check failed" }, failures)
    }
}
