package receptor.core.wire

import receptor.core.audit.ActivityCursor
import receptor.core.audit.ActivityPageRequest
import receptor.core.expected.CaseTable
import receptor.core.expected.ExpectedText

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import receptor.core.ReceptorJson
import receptor.core.auth.SignInSource
import receptor.core.remote.ConnectionRef
import receptor.core.remote.RelayPhoneId
import receptor.core.remote.RemoteNarrowing
import receptor.core.sha256Hex
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import receptor.core.update.UpdateFeedFixtures
import receptor.core.update.UpdateFeedResult

class BrokerRequestTest {
    @Test fun rpcParameterValuesAndFailuresStayIdenticalAcrossInputShapes() {
        val methods = listOf(
            "auth.register", "auth.authorize", "auth.poll", "auth.token", "auth.available", "requests.waiting",
            "call.summary", "auth.check", "audit.record", "files.share", "files.upload", "files.uploaded",
            "trigger.next", "trigger.result", "runtime.heartbeat", "unknown", "",
        )
        val values = listOf("null", "false", "true", "17", "-1", "1.9", "\"\"", "\"true\"", "\"90000\"", "[]", "{}", "\"abc\"")
        val keys = listOf("metadata", "params", "clientMetadata", "issuer", "resource", "pendingId", "form", "basicId", "basicSecret", "connection", "call", "token", "actor", "action", "detail", "outcome", "claim", "path", "bytes", "timeout_ms", "name")
        val inputs = listOf("no field" to "{}", "some fields" to """{"params":{"a":true,"b":null,"c":[],"d":3,"e":"x"},"form":{"a":false},"resource":"r","issuer":"i"}""") +
            values.map { value -> "every field $value" to keys.joinToString(",", "{", "}") { "\"$it\":$value" } }
        val table = CaseTable("method", "request")
        for (method in methods) for ((description, input) in inputs) {
            val params = ReceptorJson.parseToJsonElement(input).jsonObject
            val value = try { fields(method, params).toString() } catch (e: Exception) { "${e.javaClass.simpleName}:${e.message}" }
            table.add(value, method, description)
        }
        ExpectedText.requireMatch(this, "broker-requests.txt", table.render())
    }

    @Test fun aTriggerResultIdentifiesTheRun() {
        val params = ReceptorJson.parseToJsonElement(
            """{"run_id":"run-1","connection":"other","name":"ignored","detail":"done","outcome":"ok"}""",
        ).jsonObject
        assertEquals(listOf("run-1", "done", "ok"), fields("trigger.result", params))
        assertFailsWith<IllegalArgumentException> { fields("trigger.result", JsonObject(params - "run_id")) }
    }

    @Test fun aShareRequestSaysWhetherTheDownloadUsesTheLinkUp() {
        fun params(text: String) = ReceptorJson.parseToJsonElement(text).jsonObject
        assertEquals(listOf("tok", false), fields("files.share", params("""{"token":"tok","claim":"false"}""")))
        assertEquals(listOf("tok", true), fields("files.share", params("""{"token":"tok","claim":"true"}""")))
        assertEquals(listOf("tok", false), fields("files.share", params("""{"token":"tok","claim":false}""")))
        assertEquals(listOf("tok", true), fields("files.share", params("""{"token":"tok","claim":true}""")))
        for (bad in listOf("""{"token":"tok"}""", """{"token":"tok","claim":"yes"}""", """{"token":"tok","claim":"TRUE"}""", """{"token":"tok","claim":1}""")) {
            assertEquals("files.share without claim", kotlin.test.assertFailsWith<IllegalArgumentException>(bad) { fields("files.share", params(bad)) }.message)
        }
    }

    @Test fun anUploadRequestSaysWhetherTheUploadUsesTheLinkUpAndIsRefusedWithoutIt() {
        fun params(text: String) = ReceptorJson.parseToJsonElement(text).jsonObject
        assertEquals(listOf("tok", false), fields("files.upload", params("""{"token":"tok","claim":"false"}""")))
        assertEquals(listOf("tok", true), fields("files.upload", params("""{"token":"tok","claim":"true"}""")))
        assertEquals(listOf("tok", false), fields("files.upload", params("""{"token":"tok","claim":false}""")))
        assertEquals(listOf("tok", true), fields("files.upload", params("""{"token":"tok","claim":true}""")))
        val refused = listOf(
            """{"token":"tok"}""", """{"token":"tok","claim":null}""", """{"token":"tok","claim":""}""", """{"token":"tok","claim":"yes"}""",
            """{"token":"tok","claim":"TRUE"}""", """{"token":"tok","claim":1}""", """{"token":"tok","claim":[]}""", """{"token":"tok","claim":{}}""",
        )
        for (bad in refused) {
            assertEquals("files.upload without claim", kotlin.test.assertFailsWith<IllegalArgumentException>(bad) { fields("files.upload", params(bad)) }.message)
        }
    }

    @Test fun aShareOrUploadRequestTheRuntimeBuildsParsesBackToTheSameTokenAndClaim() {
        for (claim in listOf(false, true)) {
            val share = BrokerRequest.parse("files.share", BrokerRequest.Share("tok", claim).toWire()) as BrokerRequest.Share
            assertEquals(listOf("tok", claim), listOf(share.token, share.claim))
            val upload = BrokerRequest.parse("files.upload", BrokerRequest.Upload("tok", claim).toWire()) as BrokerRequest.Upload
            assertEquals(listOf("tok", claim), listOf(upload.token, upload.claim))
        }
    }

    @Test fun theRuntimePeeksWithClaimFalseAndClaimsWithClaimTrue() {
        assertEquals("""{"token":"tok","claim":"false"}""", BrokerRequest.Share.buildPeek("tok").toWire().toString())
        assertEquals("""{"token":"tok","claim":"true"}""", BrokerRequest.Share.buildClaim("tok").toWire().toString())
        assertEquals("""{"token":"tok","claim":"false"}""", BrokerRequest.Upload.buildPeek("tok").toWire().toString())
        assertEquals("""{"token":"tok","claim":"true"}""", BrokerRequest.Upload.buildClaim("tok").toWire().toString())
    }

    @Test fun authorizeCarriesTheSignInSourceAndAMissingOneIsUnreported() {
        fun authorize(text: String) = BrokerRequest.parse("auth.authorize", ReceptorJson.parseToJsonElement(text).jsonObject) as BrokerRequest.Authorize
        fun register(text: String) = BrokerRequest.parse("auth.register", ReceptorJson.parseToJsonElement(text).jsonObject) as BrokerRequest.Register
        assertEquals("peer:127.0.0.1", register("""{"source":"peer:127.0.0.1"}""").source.value)
        assertEquals(SignInSource.UNREPORTED, register("{}").source)
        assertEquals("peer:10.0.0.2", authorize("""{"issuer":"i","resource":"r","source":"peer:10.0.0.2"}""").source.value)
        assertEquals(SignInSource.UNREPORTED, authorize("""{"issuer":"i","resource":"r"}""").source)
        assertEquals(SignInSource.UNREPORTED, authorize("""{"issuer":"i","resource":"r","source":"""" + "x".repeat(200) + """"}""").source)
    }

    @Test fun grantEndNamesTheGrantItEnds() {
        assertEquals(listOf("rc_x"), fields("grant.end", ReceptorJson.parseToJsonElement("""{"grant":"rc_x"}""").jsonObject))
        assertEquals("grant.end without grant", kotlin.test.assertFailsWith<IllegalArgumentException> { fields("grant.end", JsonObject(emptyMap())) }.message)
    }

    @Test fun grantCreateKeepsItsLifetimeWithinOneExecCall() {
        fun lifetime(value: String) = fields("grant.create", ReceptorJson.parseToJsonElement("""{"connection_grant":"rg_x","lifetime_ms":$value}""").jsonObject)
        assertEquals(listOf("rg_x", 90_000L), lifetime("\"90000\""))
        assertEquals(listOf("rg_x", 1_000L), lifetime("\"5\""))
        assertEquals(listOf("rg_x", 3_660_000L), lifetime("\"999999999\""))
        kotlin.test.assertFailsWith<IllegalArgumentException> { lifetime("\"soon\"") }
        kotlin.test.assertFailsWith<IllegalArgumentException> { fields("grant.create", ReceptorJson.parseToJsonElement("""{"lifetime_ms":"90000"}""").jsonObject) }
    }

    @Test fun grantExtendNamesItsGrantAndAKnownLifetime() {
        fun params(text: String) = ReceptorJson.parseToJsonElement(text).jsonObject
        assertEquals(listOf("rc_x", 90_000L), fields("grant.extend", params("""{"grant":"rc_x","lifetime_ms":"90000"}""")))
        assertEquals("grant.extend without grant", kotlin.test.assertFailsWith<IllegalArgumentException> { fields("grant.extend", params("""{"lifetime_ms":"90000"}""")) }.message)
        assertEquals("grant.extend without a lifetime", kotlin.test.assertFailsWith<IllegalArgumentException> { fields("grant.extend", params("""{"grant":"rc_x"}""")) }.message)
    }

    @Test fun aUsageLineFromTheRelayReachesTheBrokerAsItsLimit() {
        val params = ReceptorJson.parseToJsonElement("""{"limit":"requests-per-day","used":2000,"allowed":2000,"resetsInSeconds":60}""").jsonObject
        assertEquals(listOf(receptor.core.gateway.GatewayUsageLimit(receptor.core.gateway.GatewayUsageLimit.Limit.REQUESTS_PER_DAY, 2000, 2000, 60)),
            fields("gateway.usage_limit", params))
        assertEquals("IllegalArgumentException:gateway.usage_limit without a known limit",
            runCatching { fields("gateway.usage_limit", JsonObject(emptyMap())) }.exceptionOrNull()!!.let { "${it.javaClass.simpleName}:${it.message}" })
    }

    @Test fun aLinkCodeReachesTheBrokerAsTheRelayIssuedIt() {
        val params = ReceptorJson.parseToJsonElement("""{"result":"issued","code":"ABCD-EFGH-JKMN","expiresInSeconds":600}""").jsonObject
        assertEquals(listOf(receptor.core.gateway.GatewayLinkCode.Issued("ABCD-EFGH-JKMN", 600)), fields("gateway.link_code", params))
        assertEquals(listOf(receptor.core.gateway.GatewayLinkCode.Failed), fields("gateway.link_code", JsonObject(emptyMap())))
    }

    @Test fun anActivityReadReachesTheBrokerAsACursorAndALimit() {
        fun params(text: String) = ReceptorJson.parseToJsonElement(text).jsonObject
        assertEquals(listOf(ActivityPageRequest(ActivityCursor.Before(41), 20)), fields("activity.page", params("""{"before":"41","limit":"20"}""")))
        assertEquals(listOf(ActivityPageRequest(ActivityCursor.Newest, ActivityPageRequest.DEFAULT_LIMIT)), fields("activity.page", JsonObject(emptyMap())))
        for (bad in listOf("""{"before":"0"}""", """{"before":"-1"}""", """{"before":"x"}""", """{"limit":"0"}""", """{"limit":"201"}""", """{"limit":"1e3"}""")) {
            kotlin.test.assertFailsWith<IllegalArgumentException>(bad) { fields("activity.page", params(bad)) }
        }
    }

    @Test fun aConnectionHealthReadReachesTheBrokerWithNothingToParse() {
        assertEquals(BrokerRequest.ConnectionHealthRead, BrokerRequest.parse("connection.health", JsonObject(emptyMap())))
    }

    @Test fun aRemoteNarrowingReachesTheBrokerWithTheEnrolledPhoneAndTheSignedCommand() {
        fun params(text: String) = ReceptorJson.parseToJsonElement(text).jsonObject
        val signature = "A".repeat(85) + "Q"
        val narrowing = """{"seq":12,"kind":"revoke","ref":"abcd2345","signature":"$signature"}"""
        val request = BrokerRequest.parse("remote.narrow", params("""{"phone":"0123456789ab","narrowing":$narrowing}""")) as BrokerRequest.Narrow
        assertEquals(listOf(RelayPhoneId.parse("0123456789ab"), 12L, RemoteNarrowing.RevokeConnection(ConnectionRef.parse("abcd2345"))), fields("remote.narrow", request.toWire()))
        val refused = listOf(
            """{"narrowing":$narrowing}""",
            """{"phone":"0123456789AB","narrowing":$narrowing}""",
            """{"phone":"0123456789ab"}""",
            """{"phone":"0123456789ab","narrowing":"$signature"}""",
            """{"phone":"0123456789ab","narrowing":{"seq":12,"kind":"resume","ref":"","signature":"$signature"}}""",
        )
        for (bad in refused) kotlin.test.assertFailsWith<IllegalArgumentException>(bad) { fields("remote.narrow", params(bad)) }
    }

    @Test fun anUpdateFeedResultCrossesFromTheShellUnchanged() {
        val found = UpdateFeedResult.Found(UpdateFeedFixtures.buildEntry())
        for (result in listOf(found, UpdateFeedResult.NoFeed, UpdateFeedResult.Refused, UpdateFeedResult.Failed)) {
            assertEquals(result, assertIs<BrokerRequest.UpdateFeed>(BrokerRequest.parse(BrokerMethod.UPDATE_FEED.key, result.toWire())).result)
        }
        assertFailsWith<IllegalArgumentException> { BrokerRequest.parse(BrokerMethod.UPDATE_FEED.key, JsonObject(emptyMap())) }
    }

    private fun fields(method: String, params: JsonObject): List<Any?> {
        return when (val request = BrokerRequest.parse(method, params)) {
            is BrokerRequest.Register -> listOf(request.metadata)
            is BrokerRequest.Authorize -> listOf(request.params, request.clientMetadata, request.issuer, request.resource)
            is BrokerRequest.Poll -> listOf(request.pendingId)
            is BrokerRequest.Token -> listOf(request.form, request.basic, request.resource)
            BrokerRequest.Available, BrokerRequest.ConnectionHealthRead -> emptyList()
            is BrokerRequest.Waiting -> listOf(request.connection)
            is BrokerRequest.Summary -> listOf(request.call)
            BrokerRequest.GatewaySupport, BrokerRequest.ApprovalSupport -> emptyList()
            is BrokerRequest.GatewayReads -> listOf(request.grant, request.source?.value)
            is BrokerRequest.Check -> listOf(request.token, request.resource)
            is BrokerRequest.Audit -> listOf(request.grant, receptor.core.audit.AuditAction.buildFromRuntime(request.tool), request.detail, request.outcome)
            is BrokerRequest.Share -> listOf(request.token, request.claim)
            is BrokerRequest.Upload -> listOf(request.token, request.claim)
            is BrokerRequest.Uploaded -> listOf(request.token, request.path, request.bytes)
            is BrokerRequest.NextTrigger -> listOf(request.timeoutMs)
            is BrokerRequest.TriggerResult -> listOf(request.runId, request.detail, request.outcome)
            is BrokerRequest.Heartbeat -> listOf(JsonObject(request.report.diagnostics.associate { it.key to it.value }))
            is BrokerRequest.EndGrant -> listOf(request.grant)
            is BrokerRequest.CreateGrant -> listOf(request.connectionGrant, request.lifetimeMs)
            is BrokerRequest.UsageLimit -> listOf(request.limit)
            is BrokerRequest.LinkCode -> listOf(request.code)
            is BrokerRequest.Activity -> listOf(request.page)
            is BrokerRequest.Narrow -> listOf(request.phoneId, request.signed.seq, request.signed.narrowing)
            is BrokerRequest.ExtendGrant -> listOf(request.grant, request.lifetimeMs)
            is BrokerRequest.UpdateFeed -> listOf(request.result)
            is BrokerRequest.EgressPolicy -> listOf(request.slot, request.uid)
            is BrokerRequest.EgressAsk -> listOf(request.slot, request.uid, request.host, request.port, request.command)
            is BrokerRequest.EgressReport -> listOf(request.slot, request.payload)
        }
    }

    @Test fun waitingAndEgressAskCarryOptionalCallId() {
        val waitingWithCall = assertIs<BrokerRequest.Waiting>(
            BrokerRequest.parse(BrokerMethod.REQUESTS_WAITING.key, ReceptorJson.parseToJsonElement("""{"connection":"c1","call":"call-9"}""").jsonObject),
        )
        assertEquals("c1", waitingWithCall.connection)
        assertEquals("call-9", waitingWithCall.callId)

        val waitingBlankCall = assertIs<BrokerRequest.Waiting>(
            BrokerRequest.parse(BrokerMethod.REQUESTS_WAITING.key, ReceptorJson.parseToJsonElement("""{"connection":"c1","call":""}""").jsonObject),
        )
        assertEquals(null, waitingBlankCall.callId)

        val ask = assertIs<BrokerRequest.EgressAsk>(
            BrokerRequest.parse(
                BrokerMethod.EGRESS_ASK.key,
                BrokerRequest.EgressAsk(receptor.core.sandbox.SandboxSlot.OFFLINE1, 10123, "example.com", 443, "curl", "call-9").toWire(),
            ),
        )
        assertEquals("call-9", ask.callId)
    }
}
