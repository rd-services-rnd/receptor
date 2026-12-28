package receptor.core.auth

import java.net.URI
import java.net.URLDecoder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.Clock
import receptor.core.ReceptorJson
import receptor.core.expected.CaseTable
import receptor.core.expected.ExpectedText
import receptor.core.sha256Hex
import receptor.core.testIds

class OAuthBoundaryTest {
    private val issuer = "https://phone.example"
    private val resource = "$issuer/mcp"
    private val redirect = "https://client.example/callback"
    private val now = 1000L
    private val values = listOf("null", "false", "17", "\"\"", "\"name\"", "[]", "{}", "[null,{},17,false,\"https://client.example/callback\"]")
    private fun obj(text: String) = ReceptorJson.parseToJsonElement(text).jsonObject
    private fun server(store: OAuthStore, gate: String? = null) = AuthServer(store, Clock { now }, {}, { gate }, recordInputFailure = {}, ids = testIds(), pairing = heldPairingWindow())
    private fun store() = MemoryOAuthStore().apply {
        putClient(OAuthClient("client", "Client", listOf(redirect), null, now))
    }
    private fun query(url: String) = URI(url).rawQuery.split('&').associate {
        val pair = it.split('=', limit = 2)
        pair[0] to URLDecoder.decode(pair[1], Charsets.UTF_8)
    }
    private fun stable(reply: AuthReply): String {
        val body = JsonObject(reply.body.filterKeys { it !in setOf("client_id", "client_secret") })
        return "${reply.status}:$body"
    }

    @Test fun registrationShapesKeepExactRepliesAndStoredValues() = runTest {
        val table = CaseTable("phone", "clients", "metadata")
        val base = "\"redirect_uris\":[\"$redirect\"]"
        val inputs = listOf("{}") + listOf("redirect_uris", "grant_types", "token_endpoint_auth_method", "client_name").flatMap { key ->
            values.map { value -> "{$base,\"$key\":$value}" }
        } + listOf(
            "{\"redirect_uris\":[\"http://remote.example/cb\",\"https://valid.example/cb\"]}",
            "{$base,\"grant_types\":[\"refresh_token\"]}",
            "{$base,\"grant_types\":[null,{},\"authorization_code\"]}",
            "{$base,\"token_endpoint_auth_method\":\"client_secret_basic\",\"client_name\":\"   \"}",
            "{$base,\"client_name\":\"${"n".repeat(90)}\"}",
        )
        for (gate in listOf(null, "Paused")) for (full in listOf(false, true)) for (input in inputs) {
            val memory = MemoryOAuthStore()
            if (full) repeat(AuthServer.MAX_CLIENTS) { memory.putClient(OAuthClient("c$it", "C", listOf(redirect), null, now)) }
            val reply = server(memory, gate).register(obj(input))
            val client = reply.body["client_id"]?.jsonPrimitive?.content?.let(memory::client)
            val stored = client?.let { listOf(it.clientName, it.redirectUris, it.secretHash != null, it.createdAt, it.metadataDocument) }
            table.add("${stable(reply)}\nstored: $stored", gate ?: "open", if (full) "full" else "room", input)
        }
        ExpectedText.requireMatch(this@OAuthBoundaryTest, "oauth-registration.txt", table.render())
    }

    @Test fun authorisationMapsKeepErrorsAndMetadataStoreOrderAndIgnoreScope() = runTest {
        val table = CaseTable("phone", "request")
        val documents = CaseTable("phone", "field", "value")
        val base = mapOf("client_id" to "client", "response_type" to "code", "code_challenge" to "", "code_challenge_method" to "S256")
        val changes = listOf("client_id", "redirect_uri", "response_type", "code_challenge", "code_challenge_method", "resource", "scope", "state")
        val inputs = listOf(emptyMap(), base) + changes.flatMap { key ->
            listOf(null, "", "bad", redirect, resource, "phone:read  phone:act unknown").map { value ->
                base.toMutableMap().apply { if (value == null) remove(key) else put(key, value) }
            }
        }
        for (gate in listOf(null, "Paused")) for (input in inputs) {
            val memory = store()
            val pending = mutableListOf<PendingAuthorization>()
            val auth = AuthServer(memory, Clock { now }, { pending += it }, { gate }, recordInputFailure = {}, ids = testIds(), pairing = heldPairingWindow())
            val reply = auth.authorizeFromTestSource(input, null, issuer, resource)
            val asked = pending.singleOrNull()?.let { listOf(it.clientId, it.redirectUri, it.issuer) }
            table.add("${listOf(reply.kind, reply.message, reply.redirect, reply.clientName)}\nasks for: $asked", gate ?: "open", input)
        }
        val cid = "https://client.example/metadata"
        for (gate in listOf(null, "Paused")) for (key in listOf("client_id", "redirect_uris", "client_name")) for (value in values) {
            val memory = MemoryOAuthStore()
            val doc = obj("{\"client_id\":\"$cid\",\"redirect_uris\":[\"http://bad.example/cb\",\"$redirect\"],\"$key\":$value}")
            val reply = server(memory, gate).authorizeFromTestSource(base + ("client_id" to cid), doc, issuer, resource)
            val stored = memory.client(cid)?.let { listOf(it.clientName, it.redirectUris, it.metadataDocument) }
            documents.add("${listOf(reply.kind, reply.message, reply.redirect, reply.clientName)}\nstored: $stored", gate ?: "open", key, value)
        }
        ExpectedText.requireMatch(this@OAuthBoundaryTest, "oauth-authorisation.txt", table.render() + "\n" + documents.render())
    }

    @Test fun tokenFormsKeepExactRefusalsAndBasicPrecedence() = runTest {
        val table = CaseTable("phone", "client secret", "basic", "form")
        val base = mapOf("client_id" to "client", "grant_type" to "authorization_code")
        val inputs = listOf(emptyMap(), base) + listOf("client_id", "grant_type", "resource", "code", "code_verifier", "refresh_token").flatMap { key ->
            listOf(null, "", "unknown", "refresh_token", resource).map { value ->
                base.toMutableMap().apply { if (value == null) remove(key) else put(key, value) }
            }
        }
        for (gate in listOf(null, "Paused")) for (secret in listOf<String?>(null, "secret"))
            for (basic in listOf(null, "client" to "secret", "unknown" to "secret", "client" to "wrong")) for (input in inputs) {
                val memory = store()
                memory.putClient(memory.client("client")!!.copy(secretHash = secret?.let(::sha256Hex)))
                val reply = stable(server(memory, gate).token(input, basic, resource))
                table.add(reply, gate ?: "open", secret, basic, input)
            }
        ExpectedText.requireMatch(this@OAuthBoundaryTest, "oauth-tokens.txt", table.render())
    }

    @Test fun aFailedCodeCheckUsesUpTheCodeAndKeepsTheConnection() = runTest {
        val cases = listOf(
            emptyMap<String, String>() to "Missing code_verifier",
            mapOf("redirect_uri" to "wrong") to "redirect_uri does not match",
            mapOf("code_verifier" to "wrong") to "PKCE verification failed",
        )
        for ((fields, description) in cases) {
            val memory = store()
            memory.putConnection(Connection("connection", "client", "Client", redirect, "grant", now, now))
            memory.putCode(AuthCode(sha256Hex("code"), "connection", "client", redirect, "challenge", resource, now))
            val auth = server(memory)
            val reply = auth.token(mapOf("client_id" to "client", "grant_type" to "authorization_code", "code" to "code") + fields, null, resource)
            assertEquals(description, reply.body["error_description"]!!.jsonPrimitive.content)
            assertNull(memory.takeCode(sha256Hex("code")))
            assertNotNull(memory.connection("connection"))
        }
        val memory = store()
        memory.putCode(AuthCode(sha256Hex("code"), "connection", "client", redirect, "challenge", resource, now))
        val refused = server(memory).token(mapOf("client_id" to "client", "grant_type" to "authorization_code", "code" to "code", "resource" to "wrong"), null, resource)
        assertEquals("Unknown resource", refused.body["error_description"]!!.jsonPrimitive.content)
        assertNotNull(memory.takeCode(sha256Hex("code")))
    }
}
