package receptor.server.hosted

import receptor.core.gateway.HostedEnrolment
import io.ktor.server.application.install
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import receptor.core.gateway.GatewayRoute
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import io.ktor.client.plugins.websocket.WebSockets as ClientWebSockets
import io.ktor.server.websocket.WebSockets as ServerWebSockets

class HostedRouteTest {
    private val relay = "http://localhost"
    private val enrolment = HostedEnrolment(relay, "0123456789ab", "a".repeat(64), "0123456789ab.example.test")
    private val home: File = Files.createTempDirectory("receptor-hosted-route").toFile()
    private val scope = CoroutineScope(Dispatchers.IO)
    private val toPhone = Channel<String>(Channel.UNLIMITED)
    @AfterTest fun clean() { home.deleteRecursively() }

    private val prefix = "0123456789ab.${"c".repeat(32)}."

    private fun hosted(block: suspend ApplicationTestBuilder.(HostedLink) -> Unit) = testApplication {
        application { install(ServerWebSockets) }
        routing {
            webSocket("/v1/phone") {
                launch { for (text in toPhone) send(Frame.Text(text)) }
                for (frame in incoming) if (frame is Frame.Text) frame.readText()
            }
        }
        val link = HostedLink(relay, HostedEnrolPass.SignIn(grantedSignInForTest), MemoryHostedStore(enrolment), buildTestGatewayLink(home, scope), scope, recordFailure = {}, client = createClient { install(ClientWebSockets) })
        link.start()
        try { block(link) } finally { link.stop() }
    }

    @Test fun `the phone has no route until the relay sends one`() = hosted { link ->
        withTimeout(10_000) { link.state.first { it is HostedLink.State.Asleep } }
        assertNull(link.route.value)
    }

    @Test fun `the route the relay sends is kept while the address is on`() = hosted { link ->
        toPhone.send("""{"t":"route","prefix":"$prefix"}""")
        assertEquals(GatewayRoute.parse(prefix), withTimeout(10_000) { link.route.first { it != null } })
    }

    @Test fun `a route that is not a routing prefix is not kept`() = hosted { link ->
        toPhone.send("""{"t":"route","prefix":"../evil"}""")
        toPhone.send("""{"t":"route","prefix":"$prefix"}""")
        assertEquals(GatewayRoute.parse(prefix), withTimeout(10_000) { link.route.first { it != null } })
    }

    @Test fun `stopping the address forgets the route`() = hosted { link ->
        toPhone.send("""{"t":"route","prefix":"$prefix"}""")
        withTimeout(10_000) { link.route.first { it != null } }
        link.stop()
        assertNull(link.route.value)
    }

    @Test fun `a socket the relay closes takes the route with it`() = testApplication {
        val closeSocket = CompletableDeferred<Unit>()
        application { install(ServerWebSockets) }
        routing {
            webSocket("/v1/phone") {
                send(Frame.Text("""{"t":"route","prefix":"$prefix"}"""))
                closeSocket.await()
                close()
            }
        }
        val link = HostedLink(relay, HostedEnrolPass.SignIn(grantedSignInForTest), MemoryHostedStore(enrolment), buildTestGatewayLink(home, scope), scope, recordFailure = {}, client = createClient { install(ClientWebSockets) })
        link.start()
        try {
            withTimeout(10_000) { link.route.first { it != null } }
            closeSocket.complete(Unit)
            withTimeout(10_000) { link.route.first { it == null } }
        } finally {
            link.stop()
        }
    }
}
