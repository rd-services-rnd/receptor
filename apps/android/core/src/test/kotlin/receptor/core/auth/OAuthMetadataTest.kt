package receptor.core.auth

import receptor.core.testIds
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.Clock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class OAuthMetadataTest {
    private val issuer = "https://phone.example"
    private val redirect = "https://client.example/callback"

    @Test fun metadataClientIsStoredBeforeRedirectRefusalsAndTheGate() = runTest {
        val id = "https://client.example/metadata"
        val doc = buildJsonObject {
            put("client_id", id)
            put("client_name", "")
            put("redirect_uris", JsonArray(listOf(JsonPrimitive("http://remote.example/cb"), JsonPrimitive(redirect))))
        }
        for (requested in listOf(redirect, "wrong")) {
            val memory = MemoryOAuthStore()
            val events = mutableListOf<String>()
            val traced = object : OAuthStore by memory {
                override fun putClient(client: OAuthClient) {
                    events += "putClient"
                    memory.putClient(client)
                }
            }
            val auth = AuthServer(traced, Clock { 1234 }, {}, { events += "gate"; "Paused" }, recordInputFailure = {}, ids = testIds(), pairing = heldPairingWindow())
            val reply = auth.authorizeFromTestSource(mapOf("client_id" to id, "redirect_uri" to requested), doc, issuer, "$issuer/mcp")
            assertEquals(if (requested == redirect) "redirect" else "error", reply.kind)
            assertEquals(if (requested == redirect) listOf("putClient", "gate") else listOf("putClient"), events)
            val stored = assertNotNull(memory.client(id))
            assertEquals("client.example", stored.clientName)
            assertEquals(listOf(redirect), stored.redirectUris)
            assertEquals(true, stored.metadataDocument)
            assertEquals(1234, stored.createdAt)
        }
    }

    @Test fun malformedMetadataClientUriKeepsItsIdAsTheFallbackName() = runTest {
        val id = "https://bad host/metadata"
        val doc = buildJsonObject {
            put("client_id", id)
            put("redirect_uris", JsonArray(listOf(JsonPrimitive(redirect))))
        }
        val memory = MemoryOAuthStore()
        val auth = AuthServer(memory, Clock { 1234 }, {}, recordInputFailure = {}, ids = testIds(), pairing = heldPairingWindow())
        val reply = auth.authorizeFromTestSource(mapOf("client_id" to id, "response_type" to "code", "code_challenge" to "", "code_challenge_method" to "S256"), doc, issuer, "$issuer/mcp")
        assertEquals("pending", reply.kind)
        assertEquals(id, reply.clientName)
        assertEquals(id, memory.client(id)!!.clientName)
    }

    @Test fun registrationGateAndCapacityRefusalsPrecedeInvalidMetadata() = runTest {
        val memory = MemoryOAuthStore()
        val events = mutableListOf<String>()
        val traced = object : OAuthStore by memory {
            override fun clientCount(): Int {
                events += "clientCount"
                return AuthServer.MAX_CLIENTS
            }
        }
        var gate: String? = "Paused"
        val auth = AuthServer(traced, Clock { 1234 }, {}, { events += "gate"; gate }, recordInputFailure = {}, ids = testIds(), pairing = heldPairingWindow())
        val empty = buildJsonObject {}
        val paused = auth.register(empty)
        assertEquals(AuthServer.oauthError(403, "access_denied", "Paused"), paused)
        assertEquals(listOf("gate"), events)
        events.clear()
        gate = null
        val full = auth.register(empty)
        assertEquals(AuthServer.oauthError(400, "invalid_client_metadata", "Too many registered clients; remove some on the phone"), full)
        assertEquals(listOf("gate", "clientCount"), events)
    }
}
