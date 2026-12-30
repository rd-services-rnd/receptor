package receptor.core.connect

import receptor.core.auth.Connection
import receptor.core.auth.SignInPath
import receptor.core.auth.hostedRef
import receptor.core.remote.ConnectionRef
import kotlin.test.Test
import kotlin.test.assertEquals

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

    @Test fun `an agent that reaches the phone directly has its sign-in at once`() =
        assertEquals(SignInCollection.COLLECTED, decide(approved.copy(path = SignInPath.ThisPhone), emptySet(), deadline))
}
