package receptor.core.connect

import receptor.core.auth.Connection
import receptor.core.auth.MatchNumber
import receptor.core.auth.MemoryOAuthStore
import receptor.core.auth.PendingAuthorization
import receptor.core.auth.SignInPath
import receptor.core.auth.SignInTargets
import receptor.core.auth.hostedRef
import receptor.core.remote.ConnectionRef
import receptor.core.testIds
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SignInCollectionTest {
    private val approved = Connection("a", "", "Claude", "", "rg_new", createdAt = 5, lastUsedAt = 5, path = SignInPath.ReceptorAddress, signedInAt = 5)
    private val earlier = approved.copy(grant = "rg_old")
    private val deadline = 5 + SignInCollection.LIMIT_MS

    private fun decide(connection: Connection, ready: Set<ConnectionRef>?, nowMs: Long = 6) = SignInCollection.decide(connection, ready, nowMs)
    private fun refOf(connection: Connection) = checkNotNull(ConnectionRef.find(connection.hostedRef()))

    @Test fun `an agent has its sign-in once the relay says so or it first asks for something`() {
        assertEquals(SignInCollection.COLLECTED, decide(approved, setOf(refOf(approved)), deadline))
        assertEquals(SignInCollection.COLLECTED, decide(approved.copy(lastUsedAt = 9), emptySet(), deadline))
        assertEquals(SignInCollection.COLLECTED, decide(approved.copy(lastUsedAt = 9), null))
    }

    @Test fun `an agent that hasn't collected its sign-in is waited for until the time runs out`() {
        assertEquals(SignInCollection.WAITING, decide(approved, emptySet()))
        assertEquals(SignInCollection.WAITING, decide(approved, setOf(refOf(earlier)), deadline - 1))
        assertEquals(SignInCollection.MISSED, decide(approved, emptySet(), deadline))
    }

    @Test fun `a relay that never reports is never waited for`() {
        assertEquals(SignInCollection.UNREPORTED, decide(approved, null))
        assertEquals(SignInCollection.UNREPORTED, decide(approved, null, deadline))
    }

    @Test fun `only a sign-in nobody collected or used can be started over`() {
        fun startsOver(connection: Connection, ready: Set<ConnectionRef>? = emptySet()) = SignInCollection.wasNeverCollected(connection, ready, deadline)

        assertTrue(startsOver(approved))
        assertFalse(startsOver(approved, setOf(refOf(approved))), "collected, not used")
        assertFalse(startsOver(approved.copy(collectedAt = 7)), "collected before the app restarted")
        assertFalse(startsOver(approved.copy(collectedAt = 7, signedInAt = 9)), "collected by an earlier sign-in")
        assertFalse(startsOver(approved.copy(lastUsedAt = 9)), "used")
        assertFalse(startsOver(approved.copy(lastUsedAt = 9, signedInAt = 12)), "used after an earlier sign-in")
        assertFalse(startsOver(approved, ready = null), "nobody can say")
    }

    @Test fun `an app is only trying again when it comes back with the same registration`() {
        val sameName = PendingAuthorization("p", "other-app", "Claude", "https://other.example/callback", 9, MatchNumber.build(testIds()), path = SignInPath.ReceptorAddress)
        val first = approved.copy(clientId = "claude", redirectUri = "https://claude.ai/callback")

        assertNull(SignInTargets.resolve(sameName, listOf(first), ref = null))
        assertEquals(first, SignInTargets.resolve(sameName.copy(clientId = "claude", redirectUri = first.redirectUri), listOf(first), ref = null))
    }

    @Test fun `a collected sign-in is remembered from its first report`() {
        val store = MemoryOAuthStore().apply { putConnection(approved); putConnection(earlier.copy(id = "b")) }

        assertEquals(listOf(approved), SignInCollection.record(setOf(refOf(approved)), store, nowMs = 7))
        assertEquals(emptyList(), SignInCollection.record(setOf(refOf(approved)), store, nowMs = 8), "said once")
        assertEquals(listOf(7L, null), store.connections().map { it.collectedAt })
    }

    @Test fun `a later sign-in of the same agent is remembered once it is collected`() {
        val again = approved.copy(collectedAt = 7, signedInAt = 9)
        val store = MemoryOAuthStore().apply { putConnection(again) }

        assertEquals(emptyList(), SignInCollection.record(setOf(refOf(again)), store, nowMs = 10), "said for the first sign-in")
        assertEquals(SignInCollection.COLLECTED, decide(store.connections().single(), emptySet(), 9 + SignInCollection.LIMIT_MS))
    }

    @Test fun `an agent's first use counts as collecting its sign-in, once`() {
        val store = MemoryOAuthStore().apply { putConnection(approved); putConnection(approved.copy(id = "b", path = SignInPath.ThisPhone)) }

        assertEquals(listOf("a", null), listOf("a", "a").map { SignInCollection.recordUse(it, store, nowMs = 7)?.id })
        assertNull(SignInCollection.recordUse("b", store, nowMs = 7), "connected at once")
        assertNull(SignInCollection.recordUse("gone", store, nowMs = 7))
        assertEquals(listOf(7L, 7L), store.connections().map { it.lastUsedAt })
    }

    @Test fun `an agent that reaches the phone directly has its sign-in at once`() =
        assertEquals(SignInCollection.COLLECTED, decide(approved.copy(path = SignInPath.ThisPhone), emptySet(), deadline))

    @Test fun `an agent that reaches the phone directly hasn't got its sign-in while it is only approved`() {
        val direct = approved.copy(path = SignInPath.WebAddress, signedInAt = null)
        assertEquals(listOf(SignInCollection.WAITING, SignInCollection.MISSED), listOf(6, deadline).map { decide(direct, ready = null, it) })
        assertEquals(SignInCollection.COLLECTED, decide(direct.copy(lastUsedAt = 6), ready = null))
    }
}
