package receptor.core.auth

import kotlinx.coroutines.test.runTest
import receptor.core.Clock
import receptor.core.ReceptorJson
import receptor.core.connection.PublicOrigin
import receptor.core.policy.AgentMode
import receptor.core.policy.RiskyAbilityId
import receptor.core.sha256Hex
import receptor.core.testIds
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AccessKeyTest {
    @Test fun `access key eligibility is explicit for every mode`() {
        val expected = mapOf(
            AgentMode.ASK_ME_FIRST to true,
            AgentMode.READ_ONLY to true,
            AgentMode.CAREFUL to true,
            AgentMode.TRUSTED to true,
            AgentMode.AUTOPILOT to true,
            AgentMode.FULL_ACCESS to false,
        )
        assertEquals(expected, AgentMode.entries.associateWith(AccessKey::isModeAllowed))
    }

    private var now = 123L
    private var closed = false
    private val store = MemoryOAuthStore()
    private val server = AuthServer(
        store, Clock { now }, {}, gate = { if (closed) "Paused" else null },
        recordInputFailure = {}, ids = testIds(), pairing = PairingWindow(Clock { now }),
    )
    private val origin = requireNotNull(PublicOrigin.findDirect("https://phone.example") {})
    private val resource = "${origin.base}/mcp"
    private fun create() = assertNotNull(server.createAccessKey(origin, "agent") { it() })

    @Test fun `only the hash is saved and a default key stops at ninety days`() = runTest {
        val key = create()
        assertTrue(key.secret.startsWith("rk_"))
        assertEquals(32, Base64.getUrlDecoder().decode(key.secret.drop(3)).size)
        val stored = assertNotNull(store.token(sha256Hex(key.secret)))
        assertEquals(TokenRecord.Kind.ACCESS_KEY, stored.kind)
        assertEquals(now + TimeUnit.DAYS.toMillis(90), stored.expiresAt)
        assertFalse(ReceptorJson.encodeToString(Connection.serializer(), key.connection).contains(key.secret))
        assertFalse(ReceptorJson.encodeToString(TokenRecord.serializer(), stored).contains(key.secret))
        assertTrue(server.isSignedIn(key.connection.id))
        assertEquals(key.connection.id, server.checkDirect(key.secret, resource)?.connectionId)
        assertNull(server.check(key.secret, resource))
        assertNull(server.checkDirect(key.secret, "https://other.example/mcp"))
        assertNull(server.checkDirect(key.secret, resource + "/"))
        closed = true
        assertNull(server.checkDirect(key.secret, resource))
        closed = false
        now = stored.expiresAt
        assertNull(server.checkDirect(key.secret, resource))
        assertNull(server.connectionForGrant(key.connection.grant))
        assertFalse(server.isSignedIn(key.connection.id))
        assertFalse(SignInTargets.isReplaceable("agent", key.connection, server::isSignedIn))
    }

    @Test fun `each key has its own grant and changing the address invalidates all of them`() = runTest {
        val first = create()
        val next = create()
        assertNotEquals(first.connection.id, next.connection.id)
        assertNotEquals(first.connection.grant, next.connection.grant)
        server.revoke(first.connection.id)
        assertNull(server.checkDirect(first.secret, resource))
        assertNotNull(server.checkDirect(next.secret, resource))
        server.changeWebAddress { it() }
        assertNull(server.checkDirect(next.secret, resource))
        assertNull(server.connectionForGrant(next.connection.grant))
    }

    @Test fun `the original mode caps every setting including custom changes`() {
        val original = create().connection.kind
        assertEquals(listOf(AgentMode.READ_ONLY), AgentMode.entries.filter { original.permits(it.settings) })
        assertNull(server.createAccessKey(origin, "agent", AgentMode.FULL_ACCESS) { it() })
        for (mode in AgentMode.entries - AgentMode.FULL_ACCESS) {
            val kind = assertNotNull(server.createAccessKey(origin, "agent", mode) { it() }).connection.kind
            assertTrue(kind.permits(mode.settings))
            RiskyAbilityId.entries.forEach { assertFalse(kind.permits(mode.settings.copy(riskyAbilities = setOf(it))), it.key) }
            assertFalse(kind.permits(AgentMode.FULL_ACCESS.settings))
        }
    }
}
