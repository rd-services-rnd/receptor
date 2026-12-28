package receptor.server.hosted

import receptor.server.TemporaryHomes
import receptor.core.gateway.HostedEnrolment
import receptor.core.gateway.HostedEnrolmentStore
import receptor.shell.Shell
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.close
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import receptor.core.wire.HostedGiveUpReport
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import io.ktor.client.plugins.websocket.WebSockets as ClientWebSockets
import io.ktor.server.websocket.WebSockets as ServerWebSockets

class HostedLinkCloseTest : TemporaryHomes() {
    private val relay = "http://localhost"
    private val enrolment = HostedEnrolment(relay, "0123456789ab", "a".repeat(64), "0123456789ab.example.test")

    private val home: File = createTestFolder("receptor-link-close")
    private val scope = CoroutineScope(Dispatchers.IO)

    private fun ApplicationTestBuilder.link(store: HostedEnrolmentStore, pass: HostedEnrolPass = HostedEnrolPass.SignIn(grantedSignInForTest)) =
        HostedLink(relay, pass, store, buildTestGatewayLink(home, scope), scope, recordFailure = {}, client = createClient { install(ClientWebSockets) })

    private suspend fun HostedLink.awaitGivenUp() = withTimeout(10_000) { state.first { it == HostedLink.State.GivenUp } }

    @Test fun `a 4002 close from the relay forgets the address and keeps a report the owner didn't ask for`() = testApplication {
        application { install(ServerWebSockets) }
        routing { webSocket("/v1/phone") { close(CloseReason(HostedLink.RELAY_DELETED_CLOSE, "deleted")) } }
        val store = MemoryHostedStore(enrolment)
        val link = link(store)
        link.start()
        try {
            link.awaitGivenUp()
            assertNull(store.saved)
            assertEquals(null to HostedGiveUpReport.Result.DONE, store.giveUp?.let { it.request to it.result })
            assertEquals(listOf("forget"), store.edits)
        } finally {
            link.stop()
        }
    }

    @Test fun `a relay that no longer knows the phone is reported as a give-up, and the phone does not enrol again`() = runBlocking {
        var enrolments = 0
        val relayStub = embeddedServer(CIO, port = 0, host = "127.0.0.1") {
            routing {
                get("/v1/phone") { call.respond(HttpStatusCode.Unauthorized) }
                post("/v1/enrol") { enrolments++; call.respond(HttpStatusCode.Forbidden) }
            }
        }.start(wait = false)
        val port = relayStub.engine.resolvedConnectors().first().port
        val control = "http://127.0.0.1:$port"
        val store = MemoryHostedStore(enrolment.copy(control = control))
        val link = HostedLink(control, HostedEnrolPass.SignIn(grantedSignInForTest), store, buildTestGatewayLink(home, scope), scope, recordFailure = {})
        link.start()
        try {
            link.awaitGivenUp()
            assertNull(store.saved)
            assertEquals(null to HostedGiveUpReport.Result.DONE, store.giveUp?.let { it.request to it.result })
            assertEquals(listOf("forget"), store.edits)
            assertEquals(0, enrolments)
        } finally {
            link.stop()
            relayStub.stop(0, 0)
        }
    }

    @Test fun `with no enrolment and no sign-in grant the link enrols nothing`() = testApplication {
        var enrolments = 0
        routing { post("/v1/enrol") { enrolments++; call.respond(HttpStatusCode.Forbidden) } }
        val store = MemoryHostedStore(null)
        val link = link(store, HostedEnrolPass.None)
        link.start()
        try {
            withTimeout(10_000) { link.state.first { it == HostedLink.State.Off } }
            assertEquals(0, enrolments)
            assertEquals(emptyList(), store.edits)
        } finally {
            link.stop()
        }
    }

    @Test fun `the Shell forgets its report once Receptor has seen it`() {
        val store = MemoryHostedStore(null)
        store.giveUp = HostedGiveUpReport(7, null, HostedGiveUpReport.Result.DONE)
        HostedLink.acknowledgeGiveUp(store, 6)
        assertEquals(7L, store.giveUp?.atMs)
        HostedLink.acknowledgeGiveUp(store, null)
        assertEquals(7L, store.giveUp?.atMs)
        HostedLink.acknowledgeGiveUp(store, 7)
        assertNull(store.giveUp)
    }
}
