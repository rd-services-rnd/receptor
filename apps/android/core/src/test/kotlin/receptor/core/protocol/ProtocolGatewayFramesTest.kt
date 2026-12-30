package receptor.core.protocol

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.ReceptorJson
import receptor.core.files.FileLinkAddress
import receptor.core.files.FileSize
import receptor.core.gateway.GatewayBinaryFrame
import receptor.core.gateway.GatewayFrameType
import receptor.core.gateway.GatewayInput
import receptor.core.gateway.GatewayReply
import receptor.core.gateway.GatewayRequestId
import receptor.core.gateway.GatewayRoute
import receptor.core.gateway.GatewayUsageLimit
import receptor.core.gateway.ReplyCredit
import receptor.core.http.BodyLimit
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ProtocolGatewayFramesTest {
    private val gateway = ProtocolRelay.getSection("gateway")
    private val frameField = gateway.getValue("frameField").jsonPrimitive.content
    private val frames = gateway.getValue("frames").jsonObject
    private val requestId = "0123456789abcdef0123456789abcdef"

    private val sampleValues = mapOf<String, JsonElement>(
        "id" to JsonPrimitive(requestId),
        "method" to JsonPrimitive("POST"),
        "path" to JsonPrimitive("/mcp"),
        "headers" to JsonObject(emptyMap()),
        "body" to JsonPrimitive(""),
        "status" to JsonPrimitive(200),
        "data" to JsonPrimitive("x"),
        "limit" to JsonPrimitive("requests-per-day"),
        "used" to JsonPrimitive(1),
        "allowed" to JsonPrimitive(2),
        "resetsInSeconds" to JsonPrimitive(3),
        "prefix" to JsonPrimitive("0123456789ab.${"c".repeat(32)}."),
        "bodyBytes" to JsonPrimitive(3),
        "bytes" to JsonPrimitive(4096),
        "ref" to JsonPrimitive("abcd2345"),
        "linked" to JsonPrimitive(false),
    )

    private fun listFrameTypesFrom(sender: String): List<String> =
        frames.filterValues { it.jsonObject.getValue("from").jsonPrimitive.content == sender }.keys.toList()

    private fun listFields(type: String): List<String> = ProtocolRelay.listTexts(frames.getValue(type).jsonObject.getValue("fields"))

    private fun listOptionalFields(type: String): List<String> =
        frames.getValue(type).jsonObject["optionalFields"]?.let(ProtocolRelay::listTexts).orEmpty()

    private fun buildFrameWithout(type: String, missing: String?, extra: List<String> = emptyList()): String {
        val fields = (listFields(type).filter { it != missing } + extra).associateWith {
            checkNotNull(sampleValues[it]) { "No sample value for the field $it of the $type frame" }
        }
        return ReceptorJson.encodeToString(JsonObject.serializer(), JsonObject(mapOf(frameField to JsonPrimitive(type)) + fields))
    }

    private fun parseFrame(text: String): GatewayInput = GatewayInput.parse(text) {}

    @Test fun theFrameTypesAndTheirFieldNameAreExactlyThoseInTheProtocolFile() {
        assertEquals(frameField, GatewayFrameType.FIELD)
        assertEquals(frames.keys, GatewayFrameType.entries.map { it.wireName }.toSet())
    }

    @Test fun theOptionalFieldsOfTheFramesAreTheByteCountOfARequestBodyTheFailureOfAReplyTheAccountOfAPhoneAndThePromiseToSayWhenAConnectionIsReady() {
        assertEquals(setOf("bodyBytes", "failed", "account", "connectionReady"), frames.keys.flatMap(::listOptionalFields).toSet())
        assertEquals(listOf(GatewayInput.BODY_BYTES_FIELD), listOptionalFields("req"))
        assertEquals(listOf(GatewayReply.END_FAILED_FIELD), listOptionalFields("end"))
        assertEquals(listOf(GatewayInput.ACCOUNT_FIELD), listOptionalFields("owner"))
        assertEquals(listOf(GatewayInput.ROUTE_READY_FIELD), listOptionalFields("route"))
    }

    private fun listPinnedOptionalValues(type: String): Map<String, JsonElement> =
        frames.getValue(type).jsonObject["optionalFieldValues"]?.jsonObject.orEmpty()

    @Test fun theFailureOfAReplyIsAFieldThatWhenPresentIsTrueAndNoOtherFrameHasSuchARule() {
        assertEquals(mapOf(GatewayReply.END_FAILED_FIELD to JsonPrimitive(true)), listPinnedOptionalValues("end"))
        assertEquals(listOf("end"), frames.keys.filter { listPinnedOptionalValues(it).isNotEmpty() })
    }

    @Test fun theEndOfAReplyNeverCarriesAFailureThatIsNotTheOnePinned() {
        val pinned = listPinnedOptionalValues("end").getValue(GatewayReply.END_FAILED_FIELD)
        listOf(false, true).forEach { isFailed ->
            val end = ReceptorJson.parseToJsonElement(GatewayReply.buildEnd(requestId, isFailed)).jsonObject
            assertEquals(if (isFailed) pinned else null, end[GatewayReply.END_FAILED_FIELD], "an end built with isFailed = $isFailed")
        }
    }

    @Test fun aFailedEndCarriesItsFieldsAndItsOptionalFieldAndNoOthers() {
        val end = ReceptorJson.parseToJsonElement(GatewayReply.buildEnd(requestId, isFailed = true)).jsonObject
        assertEquals((listFields("end") + listOptionalFields("end")).toSet(), end.keys - frameField)
        assertEquals(listFields("end").toSet(), ReceptorJson.parseToJsonElement(GatewayReply.buildEnd(requestId)).jsonObject.keys - frameField)
    }

    @Test fun theBinaryFrameKindsAndHeaderAreExactlyThoseInTheProtocolFile() {
        val binary = gateway.getValue("binaryFrames").jsonObject
        val kinds = binary.getValue("kinds").jsonObject
        assertEquals(setOf("requestBody", "replyBody"), kinds.keys)
        assertEquals(kinds.getValue("requestBody").jsonObject.getValue("code").jsonPrimitive.content.toInt(), GatewayBinaryFrame.Kind.REQUEST_BODY.code)
        assertEquals(kinds.getValue("replyBody").jsonObject.getValue("code").jsonPrimitive.content.toInt(), GatewayBinaryFrame.Kind.REPLY_BODY.code)
        assertEquals("relay", kinds.getValue("requestBody").jsonObject.getValue("from").jsonPrimitive.content)
        assertEquals("phone", kinds.getValue("replyBody").jsonObject.getValue("from").jsonPrimitive.content)
        assertEquals(binary.getValue("kindBytes").jsonPrimitive.content.toInt() + binary.getValue("idBytes").jsonPrimitive.content.toInt(), GatewayBinaryFrame.HEADER_BYTES)
        assertEquals(binary.getValue("idBytes").jsonPrimitive.content.toInt(), GatewayRequestId.BYTES)
    }

    @Test fun theLargestRequestBodyIsTheOneInTheProtocolFileForMcpAndForAnUpload() {
        val pinned = gateway.getValue("requestBodyMaxBytes").jsonPrimitive.content.toLong()
        assertEquals(pinned, BodyLimit.MCP.maxBytes)
        assertEquals(pinned, BodyLimit.GATEWAY_UPLOAD.maxBytes)
    }

    @Test fun theWindowOfReplyBytesAPhoneMaySendBeforeItNeedsCreditIsTheOneInTheProtocolFile() = runTest {
        val pinned = gateway.getValue("replyWindowBytes").jsonPrimitive.content.toLong()
        assertEquals(pinned, GatewayReply.REPLY_WINDOW_BYTES)
        val credit = ReplyCredit()
        credit.take(pinned)
        val sender = launch { credit.take(1) }
        advanceUntilIdle()
        assertFalse(sender.isCompleted, "the phone may send the window and no more without credit")
        sender.cancel()
    }

    @Test fun aCreditIsFromOneByteToAWindowAndNoOtherByteCountIsRead() {
        val pinned = gateway.getValue("replyWindowBytes").jsonPrimitive.content.toLong()
        val credit = { bytes: Long -> ReceptorJson.encodeToString(JsonObject.serializer(), JsonObject(mapOf(frameField to JsonPrimitive("credit"), "id" to JsonPrimitive(requestId), "bytes" to JsonPrimitive(bytes)))) }
        assertEquals(GatewayInput.Credit(requestId, pinned), parseFrame(credit(pinned)))
        assertEquals(GatewayInput.Credit(requestId, 1), parseFrame(credit(1)))
        assertEquals(GatewayInput.Invalid, parseFrame(credit(pinned + 1)))
        assertEquals(GatewayInput.Invalid, parseFrame(credit(0)))
    }

    @Test fun theMegabyteAndTheUploadLimitSentenceAreTheOnesInTheProtocolFile() {
        assertEquals(gateway.getValue("bytesPerMegabyte").jsonPrimitive.content.toLong(), FileSize.BYTES_PER_MB)
        assertEquals(gateway.getValue("uploadLimitText").jsonPrimitive.content, FileSize.UPLOAD_LIMIT_TEMPLATE)
    }

    @Test fun theUploadLimitTheGatewayStatesIsTheProtocolSentenceWithTheLimitInMegabytes() {
        val pinned = gateway.getValue("requestBodyMaxBytes").jsonPrimitive.content.toLong()
        val sentence = gateway.getValue("uploadLimitText").jsonPrimitive.content.replace("{mb}", (pinned / FileSize.BYTES_PER_MB).toString())
        val route = GatewayRoute.parse("0123456789ab.${"c".repeat(32)}.")!!
        assertEquals(sentence, FileLinkAddress.Gateway("https://mcp.example.test", route).uploadNote)
    }

    @Test fun theUsageLimitNamesAreExactlyThoseInTheProtocolFile() {
        assertEquals(ProtocolRelay.listTexts(gateway.getValue("usageLimits")).toSet(), GatewayUsageLimit.Limit.entries.map { it.wireName }.toSet())
    }

    @Test fun theRequestHeadersTheGatewayCarriesAreExactlyThoseInTheProtocolFile() {
        assertEquals(ProtocolRelay.listTexts(gateway.getValue("requestHeaders")).toSet(), GatewayInput.FORWARDED_HEADERS)
    }

    @Test fun theFramesOfAReplyAreExactlyTheFramesTheProtocolFileSaysThePhoneSends() {
        val sent = (GatewayReply.buildFrames(requestId, 200, emptyMap(), "x") + GatewayReply.buildConnectionEnded(receptor.core.remote.ConnectionRef.parse("abcd2345"))).map { ReceptorJson.parseToJsonElement(it).jsonObject }
        val fieldsByType = sent.associate { it.getValue(frameField).jsonPrimitive.content to (it.keys - frameField) }
        val pinned = listFrameTypesFrom("phone").associateWith { listFields(it).toSet() }
        assertEquals(pinned, fieldsByType)
    }

    @Test fun aReplyHeadCarriesExactlyItsFields() {
        val head = ReceptorJson.parseToJsonElement(GatewayReply.buildHead(requestId, 200, emptyMap())).jsonObject
        assertEquals(listFields("head").toSet(), head.keys - frameField)
        assertEquals(emptyList(), listOptionalFields("head"))
    }

    @Test fun aRequestIsReadWithItsOptionalFieldsAndWithoutThem() {
        assertTrue(parseFrame(buildFrameWithout("req", missing = null, extra = listOptionalFields("req"))) is GatewayInput.AwaitsBody)
        assertTrue(parseFrame(buildFrameWithout("req", missing = null)) is GatewayInput.Request)
    }

    @Test fun theFramesThePhoneReadsAreExactlyTheFramesTheProtocolFileSaysTheRelaySendsWithTheirFields() {
        val handled = setOf<KClass<out GatewayInput>>(GatewayInput.Request::class, GatewayInput.Cancel::class, GatewayInput.Credit::class, GatewayInput.UsageLimit::class, GatewayInput.Route::class, GatewayInput.Owner::class, GatewayInput.ConnectionReady::class)
        listFrameTypesFrom("relay").forEach { type ->
            assertTrue(parseFrame(buildFrameWithout(type, missing = null))::class in handled, "the $type frame is not handled by the phone")
            listFields(type).forEach { field ->
                assertEquals(GatewayInput.Invalid, parseFrame(buildFrameWithout(type, missing = field)), "the $type frame without $field")
            }
        }
        listFrameTypesFrom("phone").forEach { type ->
            assertEquals(GatewayInput.Ignored, parseFrame(buildFrameWithout(type, missing = null)), "the $type frame is not ignored by the phone")
        }
    }
}
