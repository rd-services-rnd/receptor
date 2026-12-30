package receptor.core.auth

import receptor.core.testIds
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import receptor.core.Clock
import receptor.core.agents.PhoneAddition
import receptor.core.sha256B64Url
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AuthServerPairingTest {
    private var now = 1_000_000L
    private val clock = Clock { now }
    private val window = PairingWindow(clock)
    private val thisPhone = PairingWindow(clock)
    private val pendings = mutableListOf<PendingAuthorization>()
    private val store = MemoryOAuthStore()
    private val server = AuthServer(store, clock, { pendings += it }, recordInputFailure = {}, ids = testIds(), pairing = window, isThisPhonePairingOpen = thisPhone::isOpen)
    private val resource = "https://phone.example/mcp"

    private suspend fun register(): String = server.register(buildJsonObject {
        put("client_name", "Claude")
        put("redirect_uris", JsonArray(listOf(JsonPrimitive(REDIRECT))))
    }).body["client_id"]!!.jsonPrimitive.content

    private suspend fun registerThenLeaveConnect(): String {
        window.hold()
        val clientId = register()
        window.release()
        now += PairingWindow.GRACE_MS
        return clientId
    }

    private suspend fun authorize(clientId: String) = server.authorizeFromTestSource(mapOf(
        "client_id" to clientId, "redirect_uri" to REDIRECT, "response_type" to "code",
        "code_challenge" to sha256B64Url("a".repeat(50)), "code_challenge_method" to "S256",
        "resource" to resource,
    ), null, "https://phone.example", resource)

    @Test fun aNamedRequestOpensOnlyItsOwnSignInAndCannotBeReplayedOrApprovedLate() = runTest {
        val client = registerThenLeaveConnect()
        val id = "a".repeat(32)
        val source = SignInSource.parse("""approval:{"id":"$id","name":"Pixel","ttlMs":1000}""")
        suspend fun submit(state: String) = server.authorize(mapOf(
            "client_id" to client, "redirect_uri" to REDIRECT, "response_type" to "code",
            "code_challenge" to sha256B64Url("a".repeat(50)), "code_challenge_method" to "S256",
            "resource" to resource, "state" to state,
        ), null, "https://phone.example", resource, source)
        assertEquals("error", submit("other").kind)
        assertEquals("pending", submit(id).kind)
        assertEquals("error", authorize(client).kind)
        assertEquals("error", submit(id).kind)
        val pending = pendings.single()
        assertEquals(SignInPath.ReceptorAddress, pending.path)
        assertEquals(now + 1000, pending.approvalDeadlineMs)
        now += 1000
        assertEquals(null, server.decide(pending.id, true))
        assertEquals("error", submit(id).kind)
    }

    @Test fun `a request made on this phone opens outside the window and shows no number`() = runTest {
        val client = registerThenLeaveConnect()
        val reply = server.authorize(mapOf(
            "client_id" to client, "redirect_uri" to REDIRECT, "response_type" to "code", "state" to "s",
            "code_challenge" to sha256B64Url("a".repeat(50)), "code_challenge_method" to "S256", "resource" to resource,
        ), null, "https://phone.example", resource, SignInSource.ofOwner(PhoneAddition("Claude")))
        assertEquals("pending", reply.kind)
        assertEquals(null, reply.matchNumber)
        assertEquals(null, pendings.single().numberToMatch)
        assertEquals(SignInPath.ReceptorAddress, pendings.single().path)
    }

    @Test fun `nothing sent from outside can pass as a request made on this phone`() =
        listOf("owner", "approval:owner", "peer:owner").forEach { assertEquals(false, SignInSource.parse(it).isFromOwner) }

    @Test fun registrationOutsideTheWindowIsRefused() = runTest {
        val reply = server.register(buildJsonObject {
            put("client_name", "Claude")
            put("redirect_uris", JsonArray(listOf(JsonPrimitive(REDIRECT))))
        })
        assertEquals(AuthServer.oauthError(403, "access_denied", AuthServer.PAIRING_CLOSED), reply)
        assertEquals(0, store.clientCount())
    }

    @Test fun signInOutsideTheWindowAsksNothingOfThePhone() = runTest {
        val clientId = registerThenLeaveConnect()
        val reply = authorize(clientId)
        assertEquals("error", reply.kind)
        assertEquals(AuthServer.PAIRING_CLOSED, reply.message)
        assertTrue(pendings.isEmpty())
    }

    @Test fun signInOutsideTheWindowStoresNoMetadataClient() = runTest {
        val reply = server.authorizeFromTestSource(mapOf(
            "client_id" to "https://client.example/meta.json", "redirect_uri" to REDIRECT, "response_type" to "code",
            "code_challenge" to sha256B64Url("a".repeat(50)), "code_challenge_method" to "S256",
        ), buildJsonObject {
            put("client_id", "https://client.example/meta.json")
            put("client_name", "Claude")
            put("redirect_uris", JsonArray(listOf(JsonPrimitive(REDIRECT))))
        }, "https://phone.example", resource)
        assertEquals(AuthServer.PAIRING_CLOSED, reply.message)
        assertEquals(0, store.clientCount())
    }

    @Test fun signInInsideTheWindowReachesThePhone() = runTest {
        window.hold()
        val clientId = register()
        assertEquals("pending", authorize(clientId).kind)
        assertEquals("Claude", pendings.single().clientName)
    }

    @Test fun aSignInStartedInTheWindowCanStillBeApprovedAfterItCloses() = runTest {
        window.hold()
        val clientId = register()
        val pendingId = authorize(clientId).pendingId!!
        window.release()
        now += PairingWindow.GRACE_MS
        server.decide(pendingId, true)
        assertEquals("redirect", server.poll(pendingId).kind)
    }

    private suspend fun registerFrom(source: SignInSource) = server.register(buildJsonObject {
        put("client_name", "Claude Code")
        put("redirect_uris", JsonArray(listOf(JsonPrimitive(REDIRECT))))
    }, source)

    private suspend fun authorizeFrom(source: SignInSource, clientId: String) = server.authorize(mapOf(
        "client_id" to clientId, "redirect_uri" to REDIRECT, "response_type" to "code",
        "code_challenge" to sha256B64Url("a".repeat(50)), "code_challenge_method" to "S256",
        "resource" to resource,
    ), null, "https://phone.example", resource, source)

    @Test fun theTerminalWindowAdmitsASignInFromThisPhone() = runTest {
        thisPhone.hold()
        val loopback = SignInSource.ofPeer("127.0.0.1")
        val clientId = registerFrom(loopback).body["client_id"]!!.jsonPrimitive.content
        assertEquals("pending", authorizeFrom(loopback, clientId).kind)
        assertEquals(SignInPath.ThisPhone, pendings.single().path)
    }

    @Test fun theTerminalWindowRefusesEveryOtherRoute() = runTest {
        val clientId = registerThenLeaveConnect()
        thisPhone.hold()
        val others = listOf(SignInSource.ofPeer("100.64.0.9"), SignInSource.ofPeer("192.168.1.4"), SignInSource.PUBLIC, SignInSource.GATEWAY, SignInSource.UNREPORTED)
        others.forEach { source ->
            assertEquals(403, registerFrom(source).status, source.value)
            assertEquals(AuthServer.PAIRING_CLOSED, authorizeFrom(source, clientId).message, source.value)
        }
        assertTrue(pendings.isEmpty())
    }

    private companion object {
        const val REDIRECT = "https://claude.ai/api/mcp/auth_callback"
    }
}
