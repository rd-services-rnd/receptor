package receptor.core.connect

import receptor.core.auth.Connection
import receptor.core.auth.ConnectionKind
import receptor.core.auth.MatchNumber
import receptor.core.auth.PendingAuthorization
import receptor.core.auth.SignInConnection
import receptor.core.auth.SignInPath
import receptor.core.auth.hostedRef
import receptor.core.remote.ConnectionRef
import receptor.core.testIds
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConnectSignInsTest {
    private val everyAgent: (Connection) -> Boolean = { true }
    private val terminal = ConnectStep.LocalAddress

    private fun connection(id: String, grant: String = "rg_$id") = Connection(
        id = id,
        clientId = "client-$id",
        clientName = "Claude Code",
        redirectUri = "http://127.0.0.1:4000/callback",
        grant = grant,
        createdAt = 0,
        lastUsedAt = 0,
        signedInAt = 0,
        path = SignInPath.ThisPhone,
    )

    private fun signInAgain(kept: Connection, grant: String) = SignInConnection.buildReplacement(
        kept,
        grant,
        PendingAuthorization(
            id = "pending-1",
            clientId = "client-new",
            clientName = kept.clientName,
            redirectUri = "http://127.0.0.1:5000/callback",
            createdAt = 10,
            match = MatchNumber.build(testIds()),
            path = SignInPath.ThisPhone,
        ),
        via = "This phone",
    )

    @Test fun findsNothingWhileNoConnectionHasSignedIn() {
        val connections = listOf(connection("a"), connection("b"))
        val stamps = ConnectSignIns.buildGrantStamps(connections)

        val used = connections.map { it.copy(lastUsedAt = 99, name = "Renamed") }

        assertNull(ConnectSignIns.findSignedInSince(stamps, used, terminal, everyAgent))
    }

    @Test fun findsAConnectionAddedSinceTheSnapshot() {
        val stamps = ConnectSignIns.buildGrantStamps(listOf(connection("a")))
        val added = connection("b")

        assertEquals(added, ConnectSignIns.findSignedInSince(stamps, listOf(connection("a"), added), terminal, everyAgent))
    }

    @Test fun findsAKeptConnectionThatSignedInAgainWithAFreshGrant() {
        val kept = connection("a", grant = "rg_old")
        val stamps = ConnectSignIns.buildGrantStamps(listOf(kept, connection("b")))
        val approved = signInAgain(kept, grant = "rg_new")
        val reconnected = approved.copy(signedInAt = 20)

        assertNull(ConnectSignIns.findSignedInSince(stamps, listOf(approved, connection("b")), terminal, everyAgent))
        assertEquals(reconnected, ConnectSignIns.findSignedInSince(stamps, listOf(reconnected, connection("b")), terminal, everyAgent))
    }

    @Test fun waitsForTheAgentRecordBeforeCallingAConnectionSignedIn() {
        val kept = connection("a", grant = "rg_old")
        val stamps = ConnectSignIns.buildGrantStamps(listOf(kept))
        val now = listOf(signInAgain(kept, grant = "rg_new").copy(signedInAt = 20), connection("b"))

        assertNull(ConnectSignIns.findSignedInSince(stamps, now, terminal) { false })
        assertEquals(connection("b"), ConnectSignIns.findSignedInSince(stamps, now, terminal) { it.id == "b" })
    }

    private val webSignIn = connection("web").copy(path = SignInPath.WebAddress)
    private val accessKey = connection("key").copy(
        path = SignInPath.WebAddress,
        kind = ConnectionKind.Key(ceiling = "read_only", hash = "hash"),
    )

    @Test fun aNewAccessKeyIsNotASignInOnTheWebAddress() {
        assertNull(ConnectSignIns.findSignedInSince(emptyMap(), listOf(accessKey), ConnectStep.WebAddress, everyAgent))
    }

    @Test fun aSignInOnTheWebAddressIsFoundBeneathALaterKeyOrASignInOnAnotherPath() {
        val elsewhere = connection("tail").copy(path = SignInPath.Tailnet("100.64.0.9"))

        assertEquals(
            webSignIn,
            ConnectSignIns.findSignedInSince(emptyMap(), listOf(webSignIn, accessKey, elsewhere), ConnectStep.WebAddress, everyAgent),
        )
    }

    @Test fun eachPageAcceptsOnlySignInsOnItsOwnRoute() {
        val routes = mapOf(
            ConnectStep.AddClient(ConnectClient.CLAUDE) to SignInPath.ReceptorAddress,
            ConnectStep.WebAddress to SignInPath.WebAddress,
            ConnectStep.Tailscale to SignInPath.Tailnet("100.64.0.9"),
            ConnectStep.LocalAddress to SignInPath.ThisPhone,
        )
        val connections = (routes.values + SignInPath.Unknown).mapIndexed { i, path -> connection("c$i").copy(path = path) }
        routes.forEach { (step, path) ->
            val accepted = connections.filter { ConnectSignIns.findSignedInSince(emptyMap(), listOf(it), step, everyAgent) != null }
            assertEquals(listOf(path), accepted.map { it.path }, "$step")
        }
    }

    @Test fun keepsNoGrantInTheSnapshot() {
        val stamps = ConnectSignIns.buildGrantStamps(listOf(connection("a", grant = "rg_secret")))

        assertEquals(setOf("a"), stamps.keys)
        assertFalse(stamps.values.any { "rg_secret" in it })
    }

    @Test fun `an agent on the Receptor address has its sign-in once the relay says so or it first asks for something`() {
        val approved = connection("a").copy(path = SignInPath.ReceptorAddress, signedInAt = 5, createdAt = 5, lastUsedAt = 5)
        val earlier = connection("b", grant = "rg_old").copy(path = SignInPath.ReceptorAddress)

        assertFalse(ConnectSignIns.hasAgentCollected(approved, emptySet()))
        assertFalse(ConnectSignIns.hasAgentCollected(approved, setOf(refOf(earlier))))
        assertTrue(ConnectSignIns.hasAgentCollected(approved, setOf(refOf(approved))))
        assertTrue(ConnectSignIns.hasAgentCollected(approved.copy(lastUsedAt = 9), emptySet()))
    }

    @Test fun `an agent that reaches the phone directly has its sign-in at once`() =
        assertTrue(ConnectSignIns.hasAgentCollected(connection("a"), emptySet()))

    private fun refOf(connection: Connection): ConnectionRef = checkNotNull(ConnectionRef.find(connection.hostedRef()))
}
