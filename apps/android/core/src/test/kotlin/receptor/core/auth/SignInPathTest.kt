package receptor.core.auth

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import receptor.core.Clock
import receptor.core.ReceptorJson
import receptor.core.sha256B64Url
import receptor.core.testIds
import kotlin.test.Test
import kotlin.test.assertEquals

class SignInPathTest {
    @Test fun `the path comes from the peer the request came from`() {
        val cases = mapOf(
            SignInSource.GATEWAY to SignInPath.ReceptorAddress,
            SignInSource.ofPeer("127.0.0.1") to SignInPath.ThisPhone,
            SignInSource.ofPeer("0:0:0:0:0:0:0:1") to SignInPath.ThisPhone,
            SignInSource.ofPeer("::1") to SignInPath.ThisPhone,
            SignInSource.ofPeer("100.64.0.9") to SignInPath.Tailnet("100.64.0.9"),
            SignInSource.ofPeer("192.168.1.5") to SignInPath.Unknown,
            SignInSource.UNREPORTED to SignInPath.Unknown,
        )
        cases.forEach { (source, path) -> assertEquals(path, SignInPath.build(source), source.value) }
    }

    @Test fun `a pending sign-in carries the path of its source, not of its Host`() = runTest {
        val pending = mutableListOf<PendingAuthorization>()
        val server = AuthServer(MemoryOAuthStore(), Clock { 1_000L }, { pending += it }, recordInputFailure = {}, ids = testIds(), pairing = heldPairingWindow())
        authorizeFromTailnetPeer(server)
        assertEquals(SignInPath.Tailnet("100.64.0.9"), pending.single().path)
    }

    @Test fun `an approved sign-in stores the path it came through on the connection`() = runTest {
        val pending = mutableListOf<PendingAuthorization>()
        val store = MemoryOAuthStore()
        val server = AuthServer(store, Clock { 1_000L }, { pending += it }, recordInputFailure = {}, ids = testIds(), pairing = heldPairingWindow())
        authorizeFromTailnetPeer(server)
        val connection = server.decide(pending.single().id, approve = true)!!
        assertEquals(SignInPath.Tailnet("100.64.0.9"), store.connection(connection.id)!!.path)
    }

    @Test fun `a stored connection reads back the path it signed in through`() {
        val paths = listOf(SignInPath.ThisPhone, SignInPath.ReceptorAddress, SignInPath.Tailnet("100.64.0.9"), SignInPath.Unknown)
        paths.forEach { path ->
            val stored = ReceptorJson.encodeToString(Connection.serializer(), connection.copy(path = path))
            assertEquals(path, ReceptorJson.decodeFromString(Connection.serializer(), stored).path, path.toString())
        }
    }

    @Test fun `a stored connection with no path reads back as an unknown path`() {
        val stored = ReceptorJson.encodeToJsonElement(Connection.serializer(), connection).jsonObject - "path"
        assertEquals(SignInPath.Unknown, ReceptorJson.decodeFromJsonElement(Connection.serializer(), JsonObject(stored)).path)
    }

    private val connection = Connection(
        id = "c1",
        clientId = "client-1",
        clientName = "Agent",
        redirectUri = "http://127.0.0.1:53682/callback",
        grant = "grant-1",
        createdAt = 0,
        lastUsedAt = 0,
    )

    private suspend fun authorizeFromTailnetPeer(server: AuthServer) {
        val clientId = server.register(buildJsonObject {
            put("client_name", "Agent")
            put("redirect_uris", JsonArray(listOf(JsonPrimitive("http://127.0.0.1:53682/callback"))))
        }).body["client_id"]!!.jsonPrimitive.content
        server.authorize(mapOf(
            "client_id" to clientId, "redirect_uri" to "http://127.0.0.1:53682/callback", "response_type" to "code",
            "code_challenge" to sha256B64Url("a".repeat(50)), "code_challenge_method" to "S256",
        ), null, "http://127.0.0.1:8977", "http://127.0.0.1:8977/mcp", SignInSource.ofPeer("100.64.0.9"))
    }
}
