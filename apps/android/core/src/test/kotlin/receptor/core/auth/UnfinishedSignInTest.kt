package receptor.core.auth

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import receptor.core.Clock
import receptor.core.connect.ConnectClient
import receptor.core.connect.ConnectSignIns
import receptor.core.connect.ConnectStep
import receptor.core.sha256B64Url
import receptor.core.testIds
import java.net.URI
import java.net.URLDecoder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class UnfinishedSignInTest {
    private var now = 1_000_000L
    private val store = MemoryOAuthStore()
    private val server = AuthServer(store, Clock { now }, {}, recordInputFailure = {}, ids = testIds(), pairing = heldPairingWindow(), pollWaitMs = 0L)
    private val resource = "https://phone.example/mcp"
    private val verifier = "a".repeat(50)
    private val hostedPage = ConnectStep.AddClient(ConnectClient.CLAUDE)

    private class Approved(val connection: Connection, val clientId: String, val code: String)

    private suspend fun register(): String = server.register(buildJsonObject {
        put("client_name", "Claude")
        put("redirect_uris", JsonArray(listOf(JsonPrimitive(REDIRECT))))
    }).body["client_id"]!!.jsonPrimitive.content

    private suspend fun approve(source: SignInSource, clientId: String): Approved {
        val pendingId = assertNotNull(server.authorize(mapOf(
            "client_id" to clientId, "redirect_uri" to REDIRECT, "response_type" to "code",
            "code_challenge" to sha256B64Url(verifier), "code_challenge_method" to "S256",
            "state" to (source.approval?.id ?: "xyz"), "resource" to resource,
        ), null, ISSUER, resource, source).pendingId)
        val connection = assertNotNull(server.decide(pendingId, true))
        val query = URI(assertNotNull(server.poll(pendingId, ISSUER).redirect)).rawQuery
        val code = query.split('&').first { it.startsWith("code=") }.removePrefix("code=")
        return Approved(connection, clientId, URLDecoder.decode(code, Charsets.UTF_8))
    }

    private suspend fun exchange(approved: Approved) {
        val reply = server.token(mapOf("grant_type" to "authorization_code", "code" to approved.code,
            "client_id" to approved.clientId, "code_verifier" to verifier), null, resource)
        assertEquals(200, reply.status, reply.body.toString())
    }

    private fun hosted(id: Char) = SignInSource.parse("""approval:{"id":"${id.toString().repeat(32)}","name":"Pixel","ttlMs":60000}""")

    private fun findUnfinished(step: ConnectStep, sinceMs: Long) = server.findUnfinishedSignIn(sinceMs, step::isAwaitingSignInFrom)

    private fun findSignedIn(stamps: Map<String, String>, step: ConnectStep) =
        ConnectSignIns.findSignedInSince(stamps, server.connections(), step) { server.isSignedIn(it.id) }

    private val web = SignInSource.PUBLIC

    @Test fun anApprovedSignInIsNeitherConnectedNorUnfinishedWhileItsCodeCanStillBeUsed() = runTest {
        val openedAtMs = now
        approve(web, register())
        now += AuthServer.CODE_TTL_MS
        assertNull(findSignedIn(emptyMap(), ConnectStep.WebAddress))
        assertNull(findUnfinished(ConnectStep.WebAddress, openedAtMs))
    }

    @Test fun anApprovedSignInIsUnfinishedOnceItsCodeRunsOut() = runTest {
        val openedAtMs = now
        val approved = approve(web, register())
        now += AuthServer.CODE_TTL_MS + 1
        assertEquals(approved.connection.id, findUnfinished(ConnectStep.WebAddress, openedAtMs)?.id)
        assertNull(findSignedIn(emptyMap(), ConnectStep.WebAddress))
    }

    @Test fun aFinishedSignInIsConnectedAndNeverUnfinished() = runTest {
        val openedAtMs = now
        val approved = approve(web, register())
        exchange(approved)
        assertEquals(approved.connection.id, findSignedIn(emptyMap(), ConnectStep.WebAddress)?.id)
        now += AuthServer.CODE_TTL_MS + 1
        assertNull(findUnfinished(ConnectStep.WebAddress, openedAtMs))
    }

    @Test fun aPageHearsNothingOfASignInOnAnotherRoute() = runTest {
        val openedAtMs = now
        approve(web, register())
        now += AuthServer.CODE_TTL_MS + 1
        listOf(hostedPage, ConnectStep.Tailscale, ConnectStep.LocalAddress).forEach { assertNull(findUnfinished(it, openedAtMs), "$it") }
    }

    @Test fun aPageHearsNothingOfASignInFromBeforeItOpened() = runTest {
        approve(web, register())
        now += AuthServer.CODE_TTL_MS + 1
        assertNull(findUnfinished(ConnectStep.WebAddress, now))
    }

    @Test fun anAbandonedHostedReconnectIsUnfinishedAndKeepsTheOldSignIn() = runTest {
        val first = approve(hosted('a'), register())
        exchange(first)
        val stamps = ConnectSignIns.buildGrantStamps(server.connections())
        now += 1
        val openedAtMs = now
        approve(hosted('b'), first.clientId)
        now += AuthServer.CODE_TTL_MS + 1
        assertEquals(first.connection.id, findUnfinished(hostedPage, openedAtMs)?.id)
        assertNull(findSignedIn(stamps, hostedPage))
        assertEquals(first.connection.grant, store.connection(first.connection.id)?.grant)
    }

    @Test fun aNewerAttemptReplacesTheUnfinishedOne() = runTest {
        val openedAtMs = now
        val clientId = register()
        approve(web, clientId)
        now += AuthServer.CODE_TTL_MS + 1
        approve(web, clientId)
        assertNull(findUnfinished(ConnectStep.WebAddress, openedAtMs))
    }

    @Test fun changingTheWebAddressDoesNotReportTheAgentItSignedOutAsConnected() = runTest {
        val used = approve(web, register())
        exchange(used)
        server.recordCallUse(used.connection.id)
        val stamps = ConnectSignIns.buildGrantStamps(server.connections())

        server.changeWebAddress { signOut -> signOut() }

        assertNull(findSignedIn(stamps, ConnectStep.WebAddress))
        exchange(approve(web, used.clientId))
        assertEquals(used.connection.id, findSignedIn(stamps, ConnectStep.WebAddress)?.id)
    }

    private companion object {
        const val ISSUER = "https://phone.example"
        const val REDIRECT = "https://claude.ai/cb"
    }
}
