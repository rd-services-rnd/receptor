package receptor.server.hosted

import receptor.server.TemporaryHomes
import receptor.core.gateway.HostedEnrolment
import receptor.core.gateway.HostedEnrolmentStore
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.plugins.HttpSend
import io.ktor.client.plugins.plugin
import io.ktor.client.plugins.websocket.WebSocketException
import io.ktor.server.application.install
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.channels.UnresolvedAddressException
import javax.net.ssl.SSLHandshakeException
import kotlin.test.Test
import kotlin.test.assertEquals
import io.ktor.client.plugins.websocket.WebSockets as ClientWebSockets
import io.ktor.server.websocket.WebSockets as ServerWebSockets

class HostedFailureTextTest : TemporaryHomes() {
    @Test fun aClosedConnectionIsWordedAsOurServersClosingIt() {
        assertEquals("Receptor's servers closed the connection", HostedLink.CLOSED_BY_SERVERS)
    }

    @Test fun aFailedGiveUpSaysOurServersCouldNotBeReached() {
        assertEquals("Couldn't reach Receptor's servers to remove this phone. Try again.", HostedLink.GIVE_UP_FAILED)
    }

    @Test fun dnsFailuresSayOurServersCannotBeFoundOnThisNetwork() {
        assertEquals("Can't find Receptor's servers on this network", HostedFailureText.describe(UnresolvedAddressException()))
        assertEquals("Can't find Receptor's servers on this network", HostedFailureText.describe(UnknownHostException("api.example.test")))
        assertEquals("Can't find Receptor's servers on this network", HostedFailureText.describe(IOException("wrapped", UnresolvedAddressException())))
    }

    @Test fun tlsFailuresSayASecureConnectionCouldNotBeMade() {
        assertEquals("Couldn't make a secure connection to Receptor's servers", HostedFailureText.describe(SSLHandshakeException("handshake")))
        assertEquals("Couldn't make a secure connection to Receptor's servers", HostedFailureText.describe(IOException("wrapped", SSLHandshakeException("handshake"))))
    }

    @Test fun timeoutFailuresSayOurServersDidNotAnswerInTime() {
        assertEquals("Receptor's servers didn't answer in time", HostedFailureText.describe(SocketTimeoutException("read timed out")))
        assertEquals("Receptor's servers didn't answer in time", HostedFailureText.describe(ConnectTimeoutException("connect timed out")))
    }

    @Test fun otherIoFailuresSayOurServersCannotBeReachedOnThisNetwork() {
        assertEquals("Can't reach Receptor's servers on this network", HostedFailureText.describe(IOException("Connection reset")))
    }

    @Test fun anEnrolmentFailureKeepsItsOwnWords() {
        assertEquals("Receptor's servers didn't accept the sign-in", HostedFailureText.describe(HostedEnrolmentReply.Failed("Receptor's servers didn't accept the sign-in")))
    }

    @Test fun aLibraryMessageNeverReachesTheOwner() {
        assertEquals(HostedFailureText.UNREACHABLE, HostedFailureText.describe(WebSocketException("Handshake exception, expected status code 101 but was 503")))
        assertEquals(HostedFailureText.UNREACHABLE, HostedFailureText.describe(IllegalStateException("Channel was closed")))
    }

    @Test fun aDnsFailureInHostedLinkReportsPlainWordsInsteadOfTheExceptionName() = testApplication {
        val state = awaitFailedState(MemoryHostedStore(enrolment), UnresolvedAddressException())
        assertEquals(HostedLink.State.Failed("Can't find Receptor's servers on this network"), state)
    }

    @Test fun aNetworkFailureWhoseMessageHolds401KeepsTheAddress() = testApplication {
        val store = MemoryHostedStore(enrolment)
        val state = awaitFailedState(store, IOException("Connection to 10.0.0.1:4011 was reset"))
        assertEquals(HostedLink.State.Failed(HostedFailureText.UNREACHABLE), state)
        assertEquals(enrolment, store.saved)
    }

    private val enrolment = HostedEnrolment("http://localhost", "0123456789ab", "a".repeat(64), "0123456789ab.example.test")

    private suspend fun ApplicationTestBuilder.awaitFailedState(store: HostedEnrolmentStore, failure: Exception): HostedLink.State {
        val home: File = createTestFolder("receptor-link-failure-text")
        val scope = CoroutineScope(Dispatchers.IO)
        application { install(ServerWebSockets) }
        val client = createClient { install(ClientWebSockets) }.apply {
            plugin(HttpSend).intercept { throw failure }
        }
        val link = HostedLink(
            "http://localhost",
            HostedEnrolPass.SignIn(grantedSignInForTest),
            store,
            buildTestGatewayLink(home, scope),
            scope,
            recordFailure = {},
            client = client,
            initialBackoffMs = 60_000L,
            maxBackoffMs = 60_000L,
        )
        link.start()
        try {
            return withTimeout(5_000) { link.state.first { it is HostedLink.State.Failed } }
        } finally {
            link.stop()
        }
    }
}
