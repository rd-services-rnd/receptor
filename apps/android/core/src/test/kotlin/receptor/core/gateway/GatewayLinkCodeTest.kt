package receptor.core.gateway

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals

class GatewayLinkCodeTest {
    @Test fun `the relay's reply is read as an issued code with its lifetime`() {
        assertEquals(GatewayLinkCode.Issued("ABCD-EFGH-JKMN", 600), GatewayLinkCode.parseReply(200, """{"code":"ABCD-EFGH-JKMN","expiresInSeconds":600}"""))
    }

    @Test fun `a gateway that is off, an unknown phone and anything else are told apart`() {
        assertEquals(GatewayLinkCode.GatewayOff, GatewayLinkCode.parseReply(404, "Not found"))
        assertEquals(GatewayLinkCode.Refused, GatewayLinkCode.parseReply(401, "Unknown phone"))
        assertEquals(GatewayLinkCode.Failed, GatewayLinkCode.parseReply(500, ""))
    }

    @Test fun `a reply whose code or lifetime is not the relay's shape is a failure`() {
        for (body in listOf("", "[]", """{"code":"ABCD-EFGH-JKMN"}""", """{"code":"abcd-efgh-jkmn","expiresInSeconds":600}""",
            """{"code":"ABCD-EFGH-JKMO","expiresInSeconds":600}""", """{"code":"ABCDEFGHJKMN","expiresInSeconds":600}""",
            """{"code":"ABCD-EFGH-JKMN","expiresInSeconds":0}""", """{"code":"ABCD-EFGH-JKMN","expiresInSeconds":"600"}""",
            """{"code":"ABCD-EFGH-JKMN","expiresInSeconds":86401}""")) {
            assertEquals(GatewayLinkCode.Failed, GatewayLinkCode.parseReply(200, body), body)
        }
    }

    @Test fun `each result crosses the wire to the broker unchanged`() {
        for (code in listOf(GatewayLinkCode.Issued("ABCD-EFGH-JKMN", 600), GatewayLinkCode.GatewayOff, GatewayLinkCode.Refused, GatewayLinkCode.Failed)) {
            assertEquals(code, GatewayLinkCode.parseWire(code.toWire()))
        }
        assertEquals(mapOf("result" to "issued", "code" to "ABCD-EFGH-JKMN", "expiresInSeconds" to "600"),
            GatewayLinkCode.Issued("ABCD-EFGH-JKMN", 600).toWire().mapValues { (it.value as JsonPrimitive).content })
    }

    @Test fun `a wire value with an unknown result or a bad code is a failure`() {
        assertEquals(GatewayLinkCode.Failed, GatewayLinkCode.parseWire(JsonObject(mapOf("result" to JsonPrimitive("later")))))
        assertEquals(GatewayLinkCode.Failed, GatewayLinkCode.parseWire(JsonObject(mapOf("result" to JsonPrimitive("issued"), "code" to JsonPrimitive("x"), "expiresInSeconds" to JsonPrimitive(600)))))
        assertEquals(GatewayLinkCode.Failed, GatewayLinkCode.parseWire(JsonObject(mapOf("result" to JsonPrimitive("issued"), "code" to JsonPrimitive("ABCD-EFGH-JKMN"), "expiresInSeconds" to JsonPrimitive("600")))))
    }

    @Test fun `an issued code stays usable until its lifetime has passed since the answer`() {
        val issued = GatewayLinkCode.Issued("ABCD-EFGH-JKMN", 600)
        assertEquals(1_600_000L, issued.toExpiresAtMs(1_000_000L))
        assertEquals(listOf(true, true, false, false), listOf(1_000_000L, 1_599_999L, 1_600_000L, 2_000_000L).map { issued.isBeforeExpiry(1_000_000L, it) })
    }
}
