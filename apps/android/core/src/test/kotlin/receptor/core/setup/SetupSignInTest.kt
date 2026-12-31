package receptor.core.setup

import receptor.core.auth.Connection
import receptor.core.auth.ConnectionKind
import receptor.core.auth.SignInPath
import receptor.core.auth.hostedRef
import receptor.core.connect.ConnectClient
import receptor.core.connect.ConnectStep
import receptor.core.connect.SignInCollection
import receptor.core.connect.SignInPlace
import receptor.core.remote.ConnectionRef
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SetupSignInTest {
    private val claude = connect("claude", "Claude", createdAt = 10)
    private val chatGpt = connect("chatgpt", "ChatGPT", createdAt = 30)
    private val first = SetupAttempt().choosing(ConnectClient.CLAUDE, isAlreadyAdded = false)
    private val another = SetupAttempt(start = SetupStart.AnotherApp(openedAtMs = 20)).choosing(ConnectClient.CHATGPT, isAlreadyAdded = false)
    private val deadline = 30 + SignInCollection.LIMIT_MS

    private fun connect(id: String, name: String, createdAt: Long) =
        Connection(id, "", name, "", id, createdAt, lastUsedAt = createdAt, path = SignInPath.ReceptorAddress)

    private fun find(attempt: SetupAttempt, vararg connections: Connection, ready: Set<ConnectionRef>? = emptySet(), isLinkOnline: Boolean = true, nowMs: Long = 31) =
        SetupSignIn.find(attempt, connections.toList(), ready, isLinkOnline, nowMs)

    private fun decidePage(signIn: SetupSignIn?) = SetupFacts(another, PhoneLink.READY, signIn = signIn).page

    @Test fun `only the app being connected moves set-up on`() {
        assertNull(find(another, claude))
        assertEquals(chatGpt, find(another, claude, chatGpt)?.connection)
        assertNull(find(another, chatGpt.copy(createdAt = 19, lastUsedAt = 19)))
        assertEquals(chatGpt, find(first, claude, chatGpt)?.connection)
    }

    @Test fun `an access key is not an app that signed in`() = assertNull(find(first, claude.copy(kind = ConnectionKind.Key(ceiling = "", hash = ""))))

    @Test fun `an approved app is finished only when it has its sign-in`() {
        val ready = setOf(checkNotNull(ConnectionRef.find(chatGpt.hostedRef())))
        assertEquals(SetupPage.CONNECT, decidePage(find(another)))
        assertEquals(SetupPage.FINISH, decidePage(find(another, chatGpt)))
        assertEquals(SetupPage.NOT_FINISHED, decidePage(find(another, chatGpt, nowMs = deadline)))
        assertEquals(SetupPage.CONNECTED, decidePage(find(another, chatGpt, ready = ready, nowMs = deadline)))
        assertEquals(SetupPage.CONNECTED, decidePage(find(another, chatGpt.copy(lastUsedAt = 40), nowMs = deadline)))
    }

    @Test fun `a phone that is still coming online waits rather than claiming the app is approved for good`() {
        assertEquals(SignInCollection.WAITING, find(another, chatGpt, ready = null, isLinkOnline = false)?.collection)
        assertEquals(SignInCollection.UNREPORTED, find(another, chatGpt, ready = null)?.collection)
    }

    @Test fun `the page says where the app that signed in is waiting`() {
        fun findPlace(attempt: SetupAttempt, connection: Connection) = checkNotNull(find(attempt, connection)).findPlace(attempt)
        assertEquals(SignInPlace.THIS_PHONE, findPlace(first, claude))
        assertEquals(SignInPlace.COMPUTER, findPlace(first.connecting(ConnectStep.AddClient(ConnectClient.CLAUDE, isOnComputer = true)), claude))
        assertEquals(SignInPlace.UNKNOWN, findPlace(another, chatGpt))
        assertEquals(SignInPlace.UNKNOWN, findPlace(first, chatGpt))
    }
}
