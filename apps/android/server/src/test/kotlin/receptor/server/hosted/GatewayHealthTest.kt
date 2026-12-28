package receptor.server.hosted

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.server.TemporaryHomes
import receptor.core.ReceptorJson
import receptor.core.connection.ConnectionHealth
import receptor.core.connection.ConnectionHealthPage
import receptor.core.connection.SignInHealth
import receptor.core.protocol.ProtocolHealth
import kotlin.test.Test
import kotlin.test.assertEquals

class GatewayHealthTest : TemporaryHomes() {
    private val home = createTestFolder("receptor-gateway-health")
    private val auth = buildTestAuthServer()
    private var reads = 0

    private fun readConnectionHealth(): ConnectionHealthPage {
        reads++
        val nowMs = System.currentTimeMillis()
        val facts = auth.connections().map { connection ->
            val signIn = SignInHealth.build(connection, auth.isSignedIn(connection.id), auth.findRefreshExpiresAt(connection.id), nowMs)
            ConnectionHealth.Facts(connection, agent = null, isPaused = false, signIn)
        }
        return ConnectionHealthPage.build(facts, callsSinceDayStart = emptyList(), dayStartMs = 0)
    }

    private val relay = GatewayRelayHarness(home, files = null, auth, ::readConnectionHealth)

    @Test fun `the dashboard's health read lists each connection with its sign-in and is never cached`() = relay.run {
        signInForTest(auth, "https://mcp.example.test/mcp")
        val reply = get("/health")
        assertEquals(200, reply.status)
        assertEquals("no-store", reply.headers.header("cache-control"))
        val connection = ReceptorJson.parseToJsonElement(reply.text).jsonObject.getValue("connections").jsonArray.single().jsonObject
        assertEquals(ProtocolHealth.listTexts("connectionFields"), connection.keys.toList())
        assertEquals(receptor.core.sha256Hex(auth.connections().single().grant).take(32), connection.getValue("ref").jsonPrimitive.content)
        assertEquals("Claude", connection.getValue("client").jsonPrimitive.content)
        assertEquals(JsonNull, connection.getValue("lastRefusal"))
        val signIn = connection.getValue("signIn").jsonObject
        assertEquals("valid", signIn.getValue("state").jsonPrimitive.content)
        assertEquals(auth.findRefreshExpiresAt(auth.connections().single().id).toString(), signIn.getValue("refreshExpiresMs").jsonPrimitive.content)
        assertEquals(1, reads)
    }

    @Test fun `a health read with a query or another method is refused before the broker is asked`() = relay.run {
        assertEquals(400, get("/health?ref=abcd2345").status)
        assertEquals(400, get("/health?ref").status)
        assertEquals(404, send("POST", "/health", emptyMap(), ByteArray(0)).status)
        assertEquals(0, reads)
    }
}
