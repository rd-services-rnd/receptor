package receptor.server.hosted

import receptor.server.TemporaryHomes
import receptor.core.gateway.HostedEnrolment
import io.ktor.client.plugins.HttpSend
import io.ktor.client.plugins.plugin
import io.ktor.server.application.install
import io.ktor.http.ContentType
import io.ktor.server.response.respondText
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import io.ktor.server.websocket.webSocket
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import receptor.core.connection.NetworkSignal
import java.io.File
import java.nio.channels.UnresolvedAddressException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import io.ktor.client.plugins.websocket.WebSockets as ClientWebSockets
import io.ktor.server.websocket.WebSockets as ServerWebSockets

class HostedLinkNetworkTest : TemporaryHomes() {
    private val relay = "http://localhost"
    private val enrolment = HostedEnrolment(relay, "0123456789ab", "a".repeat(64), "0123456789ab.example.test")
    private val home: File = createTestFolder("receptor-link-network")
    private val scope = CoroutineScope(Dispatchers.IO)

    @Test fun `a network signal wakes a link out of a long backoff after a DNS failure and reconnects at once`() = testApplication {
        val attempts = AtomicInteger(0)
        val release = CompletableDeferred<Unit>()
        application { install(ServerWebSockets) }
        routing {
            webSocket("/v1/phone") {
                release.await()
            }
        }
        val client = createClient { install(ClientWebSockets) }.apply {
            plugin(HttpSend).intercept { request ->
                if (attempts.incrementAndGet() == 1) throw UnresolvedAddressException()
                execute(request)
            }
        }
        val signals = MutableSharedFlow<NetworkSignal>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        val link = HostedLink(
            relay,
            HostedEnrolPass.SignIn(grantedSignInForTest),
            MemoryHostedStore(enrolment),
            buildTestGatewayLink(home, scope),
            scope,
            recordFailure = {},
            client = client,
            networkSignals = signals,
            initialBackoffMs = 60_000L,
            maxBackoffMs = 60_000L,
        )
        link.start()
        try {
            withTimeout(5_000) { link.state.first { it is HostedLink.State.Failed } }
            val startedAt = System.nanoTime()
            signals.tryEmit(NetworkSignal.RETRY)
            withTimeout(5_000) { link.state.first { it is HostedLink.State.Asleep } }
            val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000
            assertTrue(elapsedMs < 2_000, "Expected immediate reconnect, took ${elapsedMs}ms")
            assertEquals(2, attempts.get())
        } finally {
            release.complete(Unit)
            link.stop()
        }
    }

    @Test fun `a default network change drops an open socket and reconnects immediately`() = testApplication {
        val connected = Channel<Int>(Channel.UNLIMITED)
        val attempts = AtomicInteger(0)
        application { install(ServerWebSockets) }
        routing {
            webSocket("/v1/phone") {
                connected.send(attempts.incrementAndGet())
                for (frame in incoming) frame.data
            }
        }
        val signals = MutableSharedFlow<NetworkSignal>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        val link = HostedLink(
            relay,
            HostedEnrolPass.SignIn(grantedSignInForTest),
            MemoryHostedStore(enrolment),
            buildTestGatewayLink(home, scope),
            scope,
            recordFailure = {},
            client = createClient { install(ClientWebSockets) },
            networkSignals = signals,
            initialBackoffMs = 60_000L,
            maxBackoffMs = 60_000L,
        )
        link.start()
        try {
            assertEquals(1, withTimeout(5_000) { connected.receive() })
            withTimeout(5_000) { link.state.first { it is HostedLink.State.Asleep } }
            signals.tryEmit(NetworkSignal.RECONNECT)
            assertEquals(2, withTimeout(5_000) { connected.receive() })
            withTimeout(5_000) { link.state.first { it is HostedLink.State.Asleep } }
        } finally {
            link.stop()
        }
    }

    @Test fun `a default network change lets enrolment finish and saves its reply`() = testApplication {
        val enrolling = CompletableDeferred<Unit>()
        val finishEnrolment = CompletableDeferred<Unit>()
        val attempts = AtomicInteger()
        val store = MemoryHostedStore(null)
        application { install(ServerWebSockets) }
        routing {
            post("/v1/enrol") {
                attempts.incrementAndGet()
                enrolling.complete(Unit)
                finishEnrolment.await()
                call.respondText("""{"id":"${enrolment.id}","secret":"${enrolment.secret}","host":"${enrolment.host}"}""", ContentType.Application.Json)
            }
            webSocket("/v1/phone") { for (frame in incoming) frame.data }
        }
        val signals = MutableSharedFlow<NetworkSignal>(extraBufferCapacity = 1)
        val link = HostedLink(relay, HostedEnrolPass.SignIn(grantedSignInForTest), store, buildTestGatewayLink(home, scope),
            scope, recordFailure = {}, client = createClient { install(ClientWebSockets) }, networkSignals = signals)
        link.start()
        try {
            withTimeout(5_000) { enrolling.await() }
            signals.emit(NetworkSignal.RECONNECT)
            delay(250)
            finishEnrolment.complete(Unit)
            withTimeout(5_000) { link.state.first { it is HostedLink.State.Asleep } }
            assertEquals(enrolment, store.load())
            assertEquals(1, attempts.get())
        } finally {
            finishEnrolment.complete(Unit)
            link.stop()
        }
    }

    @Test fun `a retry signal does not disturb a link that is already connected`() = testApplication {
        val connected = Channel<Int>(Channel.UNLIMITED)
        val attempts = AtomicInteger(0)
        application { install(ServerWebSockets) }
        routing {
            webSocket("/v1/phone") {
                connected.send(attempts.incrementAndGet())
                for (frame in incoming) frame.data
            }
        }
        val signals = MutableSharedFlow<NetworkSignal>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        val link = HostedLink(
            relay,
            HostedEnrolPass.SignIn(grantedSignInForTest),
            MemoryHostedStore(enrolment),
            buildTestGatewayLink(home, scope),
            scope,
            recordFailure = {},
            client = createClient { install(ClientWebSockets) },
            networkSignals = signals,
            initialBackoffMs = 60_000L,
            maxBackoffMs = 60_000L,
        )
        link.start()
        try {
            assertEquals(1, withTimeout(5_000) { connected.receive() })
            withTimeout(5_000) { link.state.first { it is HostedLink.State.Asleep } }
            signals.tryEmit(NetworkSignal.RETRY)
            delay(300)
            assertEquals(1, attempts.get())
        } finally {
            link.stop()
        }
    }

    @Test fun `a network signal resets doubled backoff back to the initial interval`() = testApplication {
        val attemptTimes = Channel<Long>(Channel.UNLIMITED)
        val attempts = AtomicInteger(0)
        application { install(ServerWebSockets) }
        routing {
            webSocket("/v1/phone") {
                for (frame in incoming) frame.data
            }
        }
        val client = createClient { install(ClientWebSockets) }.apply {
            plugin(HttpSend).intercept { request ->
                attemptTimes.send(System.nanoTime())
                if (attempts.incrementAndGet() < 5) throw UnresolvedAddressException()
                execute(request)
            }
        }
        val signals = MutableSharedFlow<NetworkSignal>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        val link = HostedLink(
            relay,
            HostedEnrolPass.SignIn(grantedSignInForTest),
            MemoryHostedStore(enrolment),
            buildTestGatewayLink(home, scope),
            scope,
            recordFailure = {},
            client = client,
            networkSignals = signals,
            initialBackoffMs = 150L,
            maxBackoffMs = 5_000L,
        )
        link.start()
        try {
            withTimeout(5_000) { attemptTimes.receive() }
            withTimeout(5_000) { attemptTimes.receive() }
            withTimeout(5_000) { attemptTimes.receive() }
            withTimeout(5_000) { link.state.first { it is HostedLink.State.Failed } }
            signals.tryEmit(NetworkSignal.RETRY)
            val afterSignal = withTimeout(5_000) { attemptTimes.receive() }
            val afterResetBackoff = withTimeout(5_000) { attemptTimes.receive() }
            val waitAfterResetMs = (afterResetBackoff - afterSignal) / 1_000_000
            assertTrue(waitAfterResetMs < 500, "Expected reset backoff near 150ms, took ${waitAfterResetMs}ms")
        } finally {
            link.stop()
        }
    }

    @Test fun `a network signal arriving during a failing attempt retries without waiting for backoff`() = testApplication {
        val attempts = AtomicInteger(0)
        val inFirstAttempt = CompletableDeferred<Unit>()
        val finishFirstAttempt = CompletableDeferred<Unit>()
        application { install(ServerWebSockets) }
        routing {
            webSocket("/v1/phone") {
                for (frame in incoming) frame.data
            }
        }
        val client = createClient { install(ClientWebSockets) }.apply {
            plugin(HttpSend).intercept { request ->
                if (attempts.incrementAndGet() == 1) {
                    inFirstAttempt.complete(Unit)
                    finishFirstAttempt.await()
                    throw UnresolvedAddressException()
                }
                execute(request)
            }
        }
        val signals = MutableSharedFlow<NetworkSignal>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        val link = HostedLink(
            relay,
            HostedEnrolPass.SignIn(grantedSignInForTest),
            MemoryHostedStore(enrolment),
            buildTestGatewayLink(home, scope),
            scope,
            recordFailure = {},
            client = client,
            networkSignals = signals,
            initialBackoffMs = 60_000L,
            maxBackoffMs = 60_000L,
        )
        link.start()
        try {
            withTimeout(5_000) { inFirstAttempt.await() }
            signals.tryEmit(NetworkSignal.RETRY)
            finishFirstAttempt.complete(Unit)
            withTimeout(5_000) { link.state.first { it is HostedLink.State.Asleep } }
            assertEquals(2, attempts.get())
        } finally {
            finishFirstAttempt.complete(Unit)
            link.stop()
        }
    }
}
