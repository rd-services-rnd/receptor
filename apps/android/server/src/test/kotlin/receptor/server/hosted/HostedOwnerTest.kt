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
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import io.ktor.client.plugins.websocket.WebSockets as ClientWebSockets
import io.ktor.server.websocket.WebSockets as ServerWebSockets

class HostedOwnerTest {
    private val relay = "http://localhost"
    private val enrolment = HostedEnrolment(relay, "0123456789ab", "a".repeat(64), "0123456789ab.example.test")
    private val home: File = Files.createTempDirectory("receptor-hosted-owner").toFile()
    private val scope = CoroutineScope(Dispatchers.IO)
    private val toPhone = Channel<String>(Channel.UNLIMITED)
    private val prefix = "0123456789ab.${"c".repeat(32)}."
    private val linked = HostedLink.State.Asleep(enrolment.host, isLinked = true)
    private val notLinked = HostedLink.State.Asleep(enrolment.host, isLinked = false)
    @AfterTest fun clean() { home.deleteRecursively() }

    private fun ApplicationTestBuilder.link() = HostedLink(
        relay, HostedEnrolPass.SignIn(grantedSignInForTest), MemoryHostedStore(enrolment), buildTestGatewayLink(home, scope), scope,
        recordFailure = {}, client = createClient { install(ClientWebSockets) }, initialBackoffMs = 10L,
    )

    private fun hosted(block: suspend ApplicationTestBuilder.(HostedLink) -> Unit) = testApplication {
        application { install(ServerWebSockets) }
        routing {
            webSocket("/v1/phone") {
                launch { for (text in toPhone) send(Frame.Text(text)) }
                for (frame in incoming) if (frame is Frame.Text) frame.readText()
            }
        }
        val link = link()
        link.start()
        try { block(link) } finally { link.stop() }
    }

    private suspend fun HostedLink.awaitState(expected: HostedLink.State) = withTimeout(10_000) { state.first { it == expected } }

    @Test fun `an open address the relay has said nothing about is linked`() = hosted { link ->
        assertEquals(linked, withTimeout(10_000) { link.state.first { it is HostedLink.State.Asleep } })
    }

    @Test fun `the relay saying no account owns the phone marks the open address not linked, and saying it is owned clears that`() = hosted { link ->
        link.awaitState(linked)
        toPhone.send("""{"t":"owner","linked":false}""")
        link.awaitState(notLinked)
        toPhone.send("""{"t":"owner","linked":true}""")
        link.awaitState(linked)
    }

    @Test fun `the account the relay names is kept until the relay names another or unlinks the phone`() = hosted { link ->
        suspend fun sendThenReadAccount(frame: String, routeKey: Char): String? {
            val marker = "0123456789ab.${"$routeKey".repeat(32)}."
            toPhone.send(frame)
            toPhone.send("""{"t":"route","prefix":"$marker"}""")
            withTimeout(10_000) { link.route.first { it == GatewayRoute.parse(marker) } }
            return link.account?.value
        }
        assertEquals("first@example.com", sendThenReadAccount("""{"t":"owner","linked":true,"account":"first@example.com"}""", 'a'))
        assertEquals("first@example.com", sendThenReadAccount("""{"t":"owner","linked":true}""", 'b'))
        assertEquals("second@example.com", sendThenReadAccount("""{"t":"owner","linked":true,"account":"second@example.com"}""", 'c'))
        assertEquals(null, sendThenReadAccount("""{"t":"owner","linked":false}""", 'd'))
        assertEquals(null, sendThenReadAccount("""{"t":"owner","linked":true}""", 'e'))
    }

    @Test fun `a malformed owner frame leaves the address as it was`() = hosted { link ->
        link.awaitState(linked)
        toPhone.send("""{"t":"owner","linked":"no"}""")
        toPhone.send("""{"t":"owner"}""")
        toPhone.send("""{"t":"route","prefix":"$prefix"}""")
        assertEquals(GatewayRoute.parse(prefix), withTimeout(10_000) { link.route.first { it != null } })
        assertEquals(linked, link.state.value)
    }

    @Test fun `an owner frame with a field the phone doesn't know still marks the address linked`() = hosted { link ->
        for (extra in listOf(""""plan":"plus"""", """"plan":{"linked":false}""")) {
            toPhone.send("""{"t":"owner","linked":false}""")
            link.awaitState(notLinked)
            toPhone.send("""{"t":"owner","linked":true,$extra}""")
            link.awaitState(linked)
        }
    }

    @Test fun `a reconnect keeps the relay's last word until the relay speaks on the new socket`() = testApplication {
        val opened = AtomicInteger(0)
        val secondOpened = CompletableDeferred<Unit>()
        val closeFirst = CompletableDeferred<Unit>()
        val secondSocket = Channel<String>(Channel.UNLIMITED)
        application { install(ServerWebSockets) }
        routing {
            webSocket("/v1/phone") {
                if (opened.incrementAndGet() == 1) {
                    send(Frame.Text("""{"t":"owner","linked":false}"""))
                    closeFirst.await()
                    close()
                    return@webSocket
                }
                secondOpened.complete(Unit)
                launch { for (text in secondSocket) send(Frame.Text(text)) }
                for (frame in incoming) if (frame is Frame.Text) frame.readText()
            }
        }
        val link = link()
        link.start()
        try {
            link.awaitState(notLinked)
            closeFirst.complete(Unit)
            withTimeout(10_000) { secondOpened.await() }
            assertEquals(notLinked, withTimeout(10_000) { link.state.first { it is HostedLink.State.Asleep } })
            secondSocket.send("""{"t":"owner","linked":true}""")
            link.awaitState(linked)
        } finally {
            link.stop()
        }
    }
}
