package receptor.core.auth

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import receptor.core.Clock
import receptor.core.audit.AuditAction
import receptor.core.connection.HomeLine
import receptor.core.connection.findLastUsedAt
import receptor.core.sha256B64Url
import receptor.core.sha256Hex
import receptor.core.testIds
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AuthServerReplaceTest {
    private var now = 1_000_000L
    private val pendings = mutableListOf<PendingAuthorization>()
    private val logged = mutableListOf<Pair<AuditAction, String>>()
    private val store = MemoryOAuthStore()
    private val server = AuthServer(
        store, Clock { now }, { pendings += it }, log = { action, detail, _ -> logged += action to detail },
        recordInputFailure = {}, ids = testIds(), pairing = heldPairingWindow(), pollWaitMs = 0L,
    )
    private val issuer = "https://phone.example"
    private val resource = "https://phone.example/mcp"
    private val verifier = "a".repeat(50)

    private class Tokens(val access: String, val refresh: String)

    private suspend fun register(name: String = "Claude Code", redirect: String = REDIRECT): String {
        val reply = server.register(buildJsonObject {
            put("client_name", name)
            put("redirect_uris", JsonArray(listOf(JsonPrimitive(redirect))))
        })
        assertEquals(201, reply.status)
        return reply.body["client_id"]!!.jsonPrimitive.content
    }

    private suspend fun authorize(clientId: String, redirect: String = REDIRECT, source: SignInSource = TEST_SOURCE): String =
        assertNotNull(server.authorize(mapOf(
            "client_id" to clientId, "redirect_uri" to redirect, "response_type" to "code",
            "code_challenge" to sha256B64Url(verifier), "code_challenge_method" to "S256",
            "state" to (source.approval?.id ?: "xyz"), "resource" to resource,
        ), null, issuer, resource, source).pendingId)

    private suspend fun redeem(pendingId: String, clientId: String, redirect: String = REDIRECT): Tokens {
        val redirectTo = assertNotNull(server.poll(pendingId).redirect)
        val code = assertNotNull(query(redirectTo)["code"])
        val reply = server.token(mapOf("grant_type" to "authorization_code", "code" to code, "client_id" to clientId,
            "redirect_uri" to redirect, "code_verifier" to verifier, "resource" to resource), null, resource)
        assertEquals(200, reply.status, reply.body.toString())
        return Tokens(reply.body["access_token"]!!.jsonPrimitive.content, reply.body["refresh_token"]!!.jsonPrimitive.content)
    }

    private suspend fun refresh(clientId: String, token: String) =
        server.token(mapOf("grant_type" to "refresh_token", "refresh_token" to token, "client_id" to clientId), null, resource)

    private fun query(url: String) = URI(url).rawQuery.split('&').associate {
        val (k, v) = it.split('=', limit = 2); k to java.net.URLDecoder.decode(v, Charsets.UTF_8)
    }

    private suspend fun signInThenLapse(clientId: String, source: SignInSource = TEST_SOURCE): Pair<Connection, Tokens> {
        val pendingId = authorize(clientId, source = source)
        val connection = assertNotNull(server.decide(pendingId, true, via = "Your Receptor address: phone.example"))
        val tokens = redeem(pendingId, clientId)
        now += AuthServer.REFRESH_TTL_MS + 1
        assertTrue(!server.isSignedIn(connection.id))
        return assertNotNull(store.connection(connection.id)) to tokens
    }

    @Test fun replacingKeepsTheAgentAndSwapsInTheNewSignIn() = runTest {
        val (old, _) = signInThenLapse(register(), SignInSource.fromGateway("""{"id":"${"a".repeat(32)}","name":"Pixel","ttlMs":60000}"""))
        server.update(old.id) { it.copy(name = "Work laptop") }
        val newClient = register(redirect = OTHER_REDIRECT)
        val pendingId = authorize(newClient, OTHER_REDIRECT, SignInSource.ofPeer("127.0.0.1"))
        var ownerChoicesSaved = false

        val replaced = assertNotNull(server.decide(pendingId, true, name = "Claude Code 2", via = "This phone",
            target = SignInTarget.Replace(old.id)) { ownerChoicesSaved = true })

        assertEquals(replaced, store.connection(old.id))
        assertEquals(listOf(old.id), store.connections().map { it.id })
        assertEquals(old.id, replaced.id)
        assertEquals("Work laptop", replaced.name)
        assertEquals(old.createdAt, replaced.createdAt)
        assertEquals(newClient, replaced.clientId)
        assertEquals("Claude Code", replaced.clientName)
        assertEquals(OTHER_REDIRECT, replaced.redirectUri)
        assertNotEquals(old.grant, replaced.grant)
        assertTrue(replaced.grant.startsWith("rg_"))
        assertEquals(old.lastUsedAt, replaced.lastUsedAt)
        assertNull(replaced.signedInAt)
        assertEquals("This phone", replaced.via)
        assertEquals(SignInPath.ThisPhone, replaced.path)
        assertEquals(false, ownerChoicesSaved)
    }

    @Test fun theNewCodeSignsInTheKeptAgent() = runTest {
        val (old, _) = signInThenLapse(register())
        val newClient = register()
        val pendingId = authorize(newClient)
        val replaced = assertNotNull(server.decide(pendingId, true, target = SignInTarget.Replace(old.id)))

        val tokens = redeem(pendingId, newClient)

        assertEquals(now, store.connection(old.id)?.signedInAt)
        assertTrue(server.isSignedIn(old.id))
        val principal = assertNotNull(server.check(tokens.access, resource))
        assertEquals(old.id, principal.connectionId)
        assertEquals(replaced.grant, principal.grant)
        assertEquals(200, refresh(newClient, tokens.refresh).status)
    }

    @Test fun theOldSignInsTokensAreGoneAndCannotBeUsed() = runTest {
        val oldClient = register()
        val (old, oldTokens) = signInThenLapse(oldClient)
        val pendingId = authorize(oldClient)

        assertNotNull(server.decide(pendingId, true, target = SignInTarget.Replace(old.id)))

        assertNull(store.token(sha256Hex(oldTokens.access)))
        assertNull(store.token(sha256Hex(oldTokens.refresh)))
        assertEquals(400, refresh(oldClient, oldTokens.refresh).status)
        assertNull(server.check(oldTokens.access, resource))
        assertNotNull(store.connection(old.id))
    }

    @Test fun aTargetThatSignedInAgainMeanwhileIsRefusedLikeADecline() = runTest {
        val clientId = register()
        val (old, _) = signInThenLapse(clientId)
        val pendingId = authorize(register())
        store.putToken(TokenRecord("fresh", TokenRecord.Kind.REFRESH, old.id, resource, now + AuthServer.REFRESH_TTL_MS))

        assertNull(server.decide(pendingId, true, target = SignInTarget.Replace(old.id)))

        assertEquals("access_denied", query(assertNotNull(server.poll(pendingId).redirect))["error"])
        assertEquals(listOf(old), store.connections())
    }

    @Test fun aTargetOfAnotherAppOrOneThatIsGoneIsRefused() = runTest {
        val (claude, _) = signInThenLapse(register(name = "Claude"))
        val first = authorize(register())
        val second = authorize(register())

        assertNull(server.decide(first, true, target = SignInTarget.Replace(claude.id)))
        assertNull(server.decide(second, true, target = SignInTarget.Replace("missing")))

        assertEquals("access_denied", query(assertNotNull(server.poll(first).redirect))["error"])
        assertEquals("access_denied", query(assertNotNull(server.poll(second).redirect))["error"])
        assertEquals(listOf(claude), store.connections())
    }

    @Test fun aReconnectLeavesOtherConnectionsAlone() = runTest {
        val clientId = register()
        val (old, _) = signInThenLapse(clientId)
        val sibling = old.copy(id = "sibling", grant = "rg_sibling", name = "Claude Code 2")
        store.putConnection(sibling)
        logged.clear()

        val replaced = assertNotNull(server.decide(authorize(clientId), true, target = SignInTarget.Replace(old.id)))

        assertEquals(old.id, replaced.id)
        assertEquals(sibling, store.connection(sibling.id))
        assertTrue(logged.isEmpty())
    }

    @Test fun aMatchingClientAutomaticallyReconnects() = runTest {
        val clientId = register()
        val (old, _) = signInThenLapse(clientId)

        val added = assertNotNull(server.decide(authorize(clientId), true, target = SignInTarget.NewAgent))

        assertEquals(old.id, added.id)
        assertEquals(listOf(added.id), store.connections().map { it.id })
    }

    @Test fun aReconnectOfAnAgentThatNeverCalledShowsNoToolCall() = runTest {
        val (unused, _) = signInThenLapse(register())
        now += 60_000

        assertNotNull(server.decide(authorize(register()), true, target = SignInTarget.Replace(unused.id)))

        val reconnected = assertNotNull(store.connection(unused.id))
        assertNull(reconnected.findLastUsedAt())
        assertEquals(HomeLine.Unused(1), HomeLine.build(listOf(reconnected), emptySet(), emptySet()))
    }

    @Test fun aReconnectKeepsTheLastToolCall() = runTest {
        val clientId = register()
        val pendingId = authorize(clientId)
        val agent = assertNotNull(server.decide(pendingId, true))
        redeem(pendingId, clientId)
        now += 5_000
        server.recordCallUse(agent.id)
        val lastCallMs = now
        now += AuthServer.REFRESH_TTL_MS + 1

        assertNotNull(server.decide(authorize(register()), true, target = SignInTarget.Replace(agent.id)))

        assertEquals(lastCallMs, store.connection(agent.id)?.findLastUsedAt())
    }

    private companion object {
        const val REDIRECT = "http://localhost:5555/callback"
        const val OTHER_REDIRECT = "http://localhost:6666/callback"
    }
}
