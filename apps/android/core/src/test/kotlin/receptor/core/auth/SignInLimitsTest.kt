package receptor.core.auth

import receptor.core.testIds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import receptor.core.Clock
import receptor.core.ReceptorJson
import receptor.core.sha256B64Url
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SignInLimitsTest {
    private var now = 1_000_000L
    private val store = MemoryOAuthStore()
    private val server = AuthServer(store, Clock { now }, {}, recordInputFailure = {}, ids = testIds(), pairing = heldPairingWindow())
    private val resource = "https://phone.example/mcp"

    private suspend fun register(name: String = "Claude"): String = server.register(buildJsonObject {
        put("client_name", name)
        put("redirect_uris", JsonArray(listOf(JsonPrimitive(REDIRECT))))
    }).body["client_id"]!!.jsonPrimitive.content

    private suspend fun authorize(clientId: String, source: SignInSource) = server.authorize(mapOf(
        "client_id" to clientId, "redirect_uri" to REDIRECT, "response_type" to "code",
        "code_challenge" to sha256B64Url("a".repeat(50)), "code_challenge_method" to "S256",
    ), null, "https://phone.example", resource, source)

    private fun isRefusedAsBusy(reply: AuthorizeReply) = reply.redirect?.contains("error=temporarily_unavailable") == true

    @Test fun `public sign-ins share two places and leave four for other sources`() = runTest {
        val client = register()
        val public = SignInSource.PUBLIC
        assertNull(public.findPeer())
        repeat(2) { assertEquals("pending", authorize(client, public).kind) }
        assertTrue(isRefusedAsBusy(authorize(client, public)))
        for (other in listOf(SignInSource.ofPeer("100.64.0.8"), SignInSource.ofPeer("127.0.0.1"))) {
            repeat(2) { assertEquals("pending", authorize(client, other).kind) }
        }
        assertTrue(isRefusedAsBusy(authorize(client, SignInSource.ofPeer("100.64.0.9"))))
    }

    @Test fun `only the initiating address can collect a public sign-in`() = runTest {
        val id = authorize(register(), SignInSource.PUBLIC).pendingId!!
        server.decide(id, true)
        assertEquals("error", server.poll(id).kind)
        assertEquals("error", server.poll(id, "http://localhost").kind)
        assertEquals("error", server.poll(id, "https://other.example").kind)
        assertEquals("redirect", server.poll(id, "https://phone.example").kind)
    }

    @Test fun `changing web address invalidates public grants codes and approvals and preserves other agents`() = runTest {
        val web = server.decide(authorize(register(), SignInSource.PUBLIC).pendingId!!, true)!!
        val local = server.decide(authorize(register(), SignInSource.ofPeer("127.0.0.1")).pendingId!!, true)!!
        val waiting = authorize(register(), SignInSource.PUBLIC).pendingId!!
        assertEquals(SignInPath.WebAddress, web.path)
        assertTrue(server.isSignedIn(web.id))
        assertEquals(listOf(waiting), server.changeWebAddress { signOut -> signOut() })
        assertNull(server.connectionForGrant(web.grant))
        assertEquals(false, server.isSignedIn(web.id))
        assertNotNull(server.connection(web.id))
        assertNull(server.decide(waiting, true))
        assertEquals(local, server.connectionForGrant(local.grant))
        assertTrue(server.isSignedIn(local.id))
    }

    @Test fun oneSourceCannotHoldMoreThanItsShareOfWaitingSignIns() = runTest {
        val client = register()
        val attacker = SignInSource.ofPeer("10.0.0.9")
        repeat(PendingSignIn.MAX_WAITING_PER_SOURCE) { assertEquals("pending", authorize(client, attacker).kind) }
        assertTrue(isRefusedAsBusy(authorize(client, attacker)))
        assertEquals("pending", authorize(client, SignInSource.ofPeer("10.0.0.2")).kind)
    }

    @Test fun allSourcesTogetherStopAtTheOverallLimit() = runTest {
        val client = register()
        repeat(PendingSignIn.MAX_WAITING) { assertEquals("pending", authorize(client, SignInSource.ofPeer("10.0.0.$it")).kind) }
        assertTrue(isRefusedAsBusy(authorize(client, SignInSource.ofPeer("10.0.1.1"))))
    }

    @Test fun aSignInNobodyAnsweredStopsCountingWhenItTimesOut() = runTest {
        val client = register()
        val source = SignInSource.ofPeer("10.0.0.9")
        repeat(PendingSignIn.MAX_WAITING_PER_SOURCE) { authorize(client, source) }
        now += AuthServer.APPROVAL_TIMEOUT_MS
        assertEquals("pending", authorize(client, source).kind)
    }

    @Test fun anAnsweredSignInStopsCounting() = runTest {
        val client = register()
        val source = SignInSource.ofPeer("10.0.0.9")
        val first = authorize(client, source).pendingId!!
        authorize(client, source)
        server.decide(first, false)
        assertEquals("pending", authorize(client, source).kind)
    }

    @Test fun anAbandonedSignInIsForgotten() = runTest {
        val client = register()
        val id = authorize(client, SignInSource.ofPeer("10.0.0.9")).pendingId!!
        now += PendingSignIn.ABANDONED_AFTER_MS + 1
        authorize(client, SignInSource.ofPeer("10.0.0.2"))
        assertEquals("error", server.poll(id).kind)
    }

    @Test fun anUnfinishedRegistrationExpires() = runTest {
        val stale = register()
        now += UnfinishedRegistrations.TTL_MS
        register()
        assertNull(store.client(stale))
    }

    @Test fun aRegistrationThatSignedInIsKeptAfterItsConnectionIsRemoved() = runTest {
        val client = register()
        val id = authorize(client, TEST_SOURCE).pendingId!!
        val connection = assertNotNull(server.decide(id, true))
        assertEquals(Registration.FINISHED, store.client(client)!!.registration)
        server.revoke(connection.id)
        now += UnfinishedRegistrations.TTL_MS * 10
        register()
        assertNotNull(store.client(client))
    }

    @Test fun aRegistrationWaitingOnThePhoneIsNotExpired() = runTest {
        val client = register()
        now += UnfinishedRegistrations.TTL_MS - AuthServer.APPROVAL_TIMEOUT_MS
        authorize(client, TEST_SOURCE)
        now += AuthServer.APPROVAL_TIMEOUT_MS
        register()
        assertNotNull(store.client(client))
    }

    @Test fun anAbandonedSignInNoLongerKeepsItsRegistration() = runTest {
        val client = register()
        authorize(client, TEST_SOURCE)
        now += UnfinishedRegistrations.TTL_MS
        register()
        assertNull(store.client(client))
    }

    @Test fun aFloodOfRegistrationsPushesOutTheOldestUnfinishedOnes() = runTest {
        val first = register()
        repeat(UnfinishedRegistrations.MAX_KEPT) { now += 1; register() }
        assertNull(store.client(first))
        assertEquals(UnfinishedRegistrations.MAX_KEPT, store.clientCount())
        val latest = register()
        assertNotNull(store.client(latest))
    }

    @Test fun aClientStoredByAnOlderBuildCountsAsFinished() {
        val stored = """{"clientId":"rc_old","clientName":"Claude","redirectUris":["$REDIRECT"],"createdAt":1}"""
        assertEquals(Registration.FINISHED, ReceptorJson.decodeFromString(OAuthClient.serializer(), stored).registration)
    }

    @Test fun parallelSignInsFromOneSourceStillStopAtItsShare() = runBlocking {
        val client = register()
        val pendings = java.util.concurrent.atomic.AtomicInteger()
        val server = AuthServer(store, Clock { now }, { pendings.incrementAndGet() }, recordInputFailure = {}, ids = testIds(), pairing = heldPairingWindow())
        val source = SignInSource.ofPeer("10.0.0.9")
        (1..64).map {
            async(Dispatchers.Default) {
                server.authorize(mapOf(
                    "client_id" to client, "redirect_uri" to REDIRECT, "response_type" to "code",
                    "code_challenge" to sha256B64Url("a".repeat(50)), "code_challenge_method" to "S256",
                ), null, "https://phone.example", resource, source)
            }
        }.awaitAll()
        assertEquals(PendingSignIn.MAX_WAITING_PER_SOURCE, pendings.get())
    }

    @Test fun anApprovedMetadataClientStaysFinishedWhenItSignsInAgain() = runTest {
        val id = "https://client.example/meta.json"
        val doc = buildJsonObject {
            put("client_id", id)
            put("client_name", "Claude")
            put("redirect_uris", JsonArray(listOf(JsonPrimitive(REDIRECT))))
        }
        fun params() = mapOf(
            "client_id" to id, "redirect_uri" to REDIRECT, "response_type" to "code",
            "code_challenge" to sha256B64Url("a".repeat(50)), "code_challenge_method" to "S256",
        )
        val first = server.authorize(params(), doc, "https://phone.example", resource, TEST_SOURCE).pendingId!!
        assertEquals(Registration.UNFINISHED, store.client(id)!!.registration)
        server.decide(first, true)
        server.authorize(params(), doc, "https://phone.example", resource, TEST_SOURCE)
        assertEquals(Registration.FINISHED, store.client(id)!!.registration)
    }

    private suspend fun authorizeMetadataClient(id: String) = server.authorize(mapOf(
        "client_id" to id, "redirect_uri" to REDIRECT, "response_type" to "code",
        "code_challenge" to sha256B64Url("a".repeat(50)), "code_challenge_method" to "S256",
    ), buildJsonObject {
        put("client_id", id)
        put("client_name", "Claude")
        put("redirect_uris", JsonArray(listOf(JsonPrimitive(REDIRECT))))
    }, "https://phone.example", resource, TEST_SOURCE)

    @Test fun signingInAgainKeepsAnUnfinishedMetadataClientsFirstSeenTime() = runTest {
        val id = "https://client.example/meta.json"
        val firstSeen = now
        authorizeMetadataClient(id)
        now += 1_000
        authorizeMetadataClient(id)
        assertEquals(firstSeen, store.client(id)!!.createdAt)
    }

    @Test fun anUnfinishedMetadataClientExpiresWhenAnotherSignsIn() = runTest {
        val stale = "https://stale.example/meta.json"
        server.decide(authorizeMetadataClient(stale).pendingId!!, false)
        now += UnfinishedRegistrations.TTL_MS
        authorizeMetadataClient("https://client.example/meta.json")
        assertNull(store.client(stale))
    }

    @Test fun parallelApprovalsOfOneSignInMakeOneConnection() = runBlocking {
        val client = register()
        repeat(50) {
            val id = authorize(client, SignInSource.ofPeer("10.0.0.$it")).pendingId!!
            val made = (1..16).map { async(Dispatchers.Default) { server.decide(id, true) } }.awaitAll()
            assertEquals(1, made.count { it != null })
            now += AuthServer.APPROVAL_TIMEOUT_MS + 1
        }
    }

    private companion object {
        const val REDIRECT = "https://claude.ai/api/mcp/auth_callback"
    }
}
