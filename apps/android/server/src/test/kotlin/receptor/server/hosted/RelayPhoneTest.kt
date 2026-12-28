package receptor.server.hosted

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.ReceptorJson
import receptor.core.remote.ConnectionRef
import receptor.core.remote.P256TestSigner
import receptor.core.remote.RelayPhoneId
import receptor.core.remote.RemoteNarrowing
import receptor.core.sha256B64Url
import receptor.server.TemporaryHomes
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RelayPhoneTest : TemporaryHomes() {
    private val clientId = "https://claude.ai/oauth/client"
    private val callback = "https://claude.ai/callback"
    private val verifier = "v".repeat(64)
    private val state = "a".repeat(32)
    private val phoneId = "0123456789ab"
    private val relayKey = P256TestSigner.newKeyPair()
    private val events = Channel<RelayPhoneEvent>(Channel.UNLIMITED)
    private val failures = CopyOnWriteArrayList<String>()
    private lateinit var phone: RelayPhone

    private val environment = mapOf(
        RelayPhoneSettings.CONTROL to "http://localhost",
        RelayPhoneSettings.GATEWAY to "https://mcp.receptor.localhost",
        RelayPhoneSettings.NAME to "Pixel",
        RelayPhoneSettings.NARROW_KEY to P256TestSigner.toBuiltInText(relayKey),
        RelayPhoneSettings.ENROLMENT_ID to phoneId,
        RelayPhoneSettings.ENROLMENT_SECRET to "b".repeat(64),
        RelayPhoneSettings.CLIENT_DOCUMENTS to """[{"client_id":"$clientId","client_name":"Claude","redirect_uris":["$callback"]}]""",
    )

    private fun relay(block: suspend GatewayRelayHarness.() -> Unit) = GatewayRelayHarness(createTestFolder("receptor-harness"), files = null).runWithPhone({ client ->
        phone = RelayPhone(
            RelayPhoneSettings.parse(environment), createTestFolder("receptor-relay-phone"), client, CoroutineScope(Dispatchers.IO),
            report = { events.trySend(it) }, recordFailure = failures::add, afterReplyDelayMs = 60_000,
        )
        phone.run(RelayPhoneCommand.ONLINE)
        val stop = { phone.run(RelayPhoneCommand.QUIT) }
        stop
    }) {
        assertEquals(RelayPhoneEvent.Online, nextEvent())
        assertEquals(RelayPhoneEvent.Owner(isLinked = true), nextEvent())
        block()
    }

    private suspend fun nextEvent() = withTimeout(20_000) { events.receive() }

    private suspend fun GatewayRelayHarness.askToConnect(): JsonObject = get(
        "/authorize?response_type=code&client_id=$clientId&redirect_uri=$callback&code_challenge=${sha256B64Url(verifier)}&code_challenge_method=S256&state=$state",
        mapOf("accept" to "application/json", "x-receptor-approval" to """{"id":"$state","name":"Pixel","ttlMs":60000}"""),
    ).toJson()

    private suspend fun GatewayRelayHarness.readAnswer(id: String): JsonObject = get("/authorize/wait?id=$id", mapOf("accept" to "application/json")).toJson()

    private suspend fun GatewayRelayHarness.signIn(): JsonObject {
        val location = readAnswer(askToConnect().text("id")).text("location")
        val code = Regex("code=([^&]+)").find(location)!!.groupValues[1]
        val form = "grant_type=authorization_code&code=$code&client_id=$clientId&redirect_uri=$callback&code_verifier=$verifier"
        return send("POST", "/token", mapOf("content-type" to "application/x-www-form-urlencoded", "x-receptor-device-sets" to "1"), form.toByteArray()).toJson()
    }

    private suspend fun GatewayRelayHarness.exec(token: String, command: String): GatewayRelayHarness.Reply {
        val body = """{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"exec","arguments":{"cmd":"$command"},"_meta":{"io.modelcontextprotocol/protocolVersion":"2026-07-28"}}}"""
        val headers = mapOf(
            "authorization" to "Bearer $token", "accept" to "application/json", "content-type" to "application/json",
            "mcp-protocol-version" to "2026-07-28", "mcp-method" to "tools/call", "mcp-name" to "exec", "x-receptor-device-sets" to "1",
        )
        return send("POST", "/mcp", headers, body.toByteArray())
    }

    private suspend fun GatewayRelayHarness.narrow(seq: Long, narrowing: RemoteNarrowing, key: java.security.KeyPair = relayKey): String {
        val signed = P256TestSigner.sign(key, RelayPhoneId.parse(phoneId), seq, narrowing)
        return send("POST", "/narrow", mapOf("content-type" to "application/json"), signed.toWire().toString().toByteArray()).text
    }

    @Test fun `it signs an agent in, runs its call and lets the relay's signature disconnect it`() = relay {
        val tokens = signIn()
        val request = nextEvent() as RelayPhoneEvent.Request
        assertEquals("Claude", request.client)
        val access = tokens.text("access_token")
        val ref = tokens.text("connection_ref")
        phone.run(RelayPhoneCommand.CONNECTIONS)
        assertEquals(RelayPhoneEvent.Connections(listOf(ref)), nextEvent())

        val ran = exec(access, "echo from-the-phone")
        assertEquals(200, ran.status)
        assertTrue("from-the-phone" in ran.text, ran.text)
        val health = get("/health").toJson().getValue("connections").jsonArray.single().jsonObject
        assertEquals(listOf(ref, "1"), listOf(health.text("ref"), health.text("callsToday")))

        val revoke = RemoteNarrowing.RevokeConnection(ConnectionRef.parse(ref))
        assertEquals("""{"result":"refused"}""", narrow(1, revoke, P256TestSigner.newKeyPair()))
        assertEquals("""{"result":"applied"}""", narrow(2, revoke))
        assertEquals(RelayPhoneEvent.Narrowed(revoke), nextEvent())
        assertEquals("""{"result":"refused"}""", narrow(2, revoke))
        assertEquals(401, exec(access, "echo no").status)

        phone.run(RelayPhoneCommand.OFFLINE)
        assertEquals(RelayPhoneEvent.Offline, nextEvent())
        phone.run(RelayPhoneCommand.ONLINE)
        assertEquals(RelayPhoneEvent.Online, nextEvent())
        val ended = readJson()
        assertEquals(listOf("connection_ended", ref), listOf(ended.text("t"), ended.text("ref")))
    }

    @Test fun `a held request waits until the owner answers it`() = relay {
        phone.run(RelayPhoneCommand.HOLD)
        val asked = askToConnect()
        assertEquals("waiting", asked.text("status"))
        assertEquals(RelayPhoneEvent.Request("Claude", asked.text("matchNumber")), nextEvent())
        phone.run(RelayPhoneCommand.APPROVE)
        assertTrue("code=" in readAnswer(asked.text("id")).text("location"))
    }

    @Test fun `a declined request goes back to the app refused`() = relay {
        phone.run(RelayPhoneCommand.DECLINE)
        assertTrue("error=access_denied" in readAnswer(askToConnect().text("id")).text("location"))
    }

    @Test fun `a paused agent's call is refused and health says so`() = relay {
        val tokens = signIn()
        nextEvent()
        val pause = RemoteNarrowing.PauseAgent(ConnectionRef.parse(tokens.text("connection_ref")))
        assertEquals("""{"result":"applied"}""", narrow(1, pause))
        assertTrue("paused Claude on the phone" in exec(tokens.text("access_token"), "echo no").text)
        assertEquals(JsonPrimitive(true), get("/health").toJson().getValue("connections").jsonArray.single().jsonObject["isPaused"])
    }

    @Test fun `it reports the relay's word on the owner`() = relay {
        sendText("""{"t":"owner","linked":false}""")
        assertEquals(RelayPhoneEvent.Owner(isLinked = false), nextEvent())
    }

    @Test fun `it starts only against this computer and only with a readable relay key`() {
        for (name in listOf(RelayPhoneSettings.CONTROL, RelayPhoneSettings.GATEWAY)) {
            for (address in listOf("https://relay.example", "https://localhost.example", "https://127.0.0.1.example")) {
                assertFailsWith<IllegalArgumentException> { RelayPhoneSettings.parse(environment + (name to address)) }
            }
        }
        assertFailsWith<IllegalArgumentException> { RelayPhoneSettings.parse(environment + (RelayPhoneSettings.NARROW_KEY to "key")) }
        assertFailsWith<IllegalArgumentException> { RelayPhoneSettings.parse(environment - RelayPhoneSettings.ENROLMENT_SECRET) }
    }

    @Test fun `a line it can't read is recorded and runs nothing`() {
        assertEquals(RelayPhoneCommand.HOLD, RelayPhoneCommand.find("""{"do":"hold"}""", failures::add))
        assertNull(RelayPhoneCommand.find("hold", failures::add))
        assertNull(RelayPhoneCommand.find("""{"do":"dance"}""", failures::add))
        assertEquals(listOf("Relay phone command unreadable", "Relay phone command unknown"), failures)
    }

    @Test fun `each event is one line of JSON`() {
        val revoke = RemoteNarrowing.RevokeConnection(ConnectionRef.parse("abcd2345"))
        assertEquals("""{"event":"online"}""", RelayPhoneEvent.Online.toLine())
        assertEquals("""{"event":"request","client":"Claude","matchNumber":"42"}""", RelayPhoneEvent.Request("Claude", "42").toLine())
        assertEquals("""{"event":"narrowed","kind":"revoke","ref":"abcd2345"}""", RelayPhoneEvent.Narrowed(revoke).toLine())
        assertEquals("""{"event":"connections","refs":["abcd2345"]}""", RelayPhoneEvent.Connections(listOf("abcd2345")).toLine())
        assertEquals("""{"event":"owner","linked":true}""", RelayPhoneEvent.Owner(isLinked = true).toLine())
    }

    private fun GatewayRelayHarness.Reply.toJson(): JsonObject = ReceptorJson.parseToJsonElement(text).jsonObject

    private fun JsonObject.text(name: String): String = getValue(name).jsonPrimitive.content
}
