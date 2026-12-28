package receptor.server.hosted

import receptor.server.TemporaryHomes
import receptor.core.gateway.HostedEnrolment
import receptor.core.gateway.HostedEnrolmentStore
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.respond
import io.ktor.server.routing.delete
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import receptor.core.wire.HostedGiveUpReport
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HostedGiveUpTest : TemporaryHomes() {
    private val relay = "http://localhost"
    private val request = "AbCdEfGhIjKlMnOpQrSt_-"
    private val enrolment = HostedEnrolment(relay, "0123456789ab", "a".repeat(64), "0123456789ab.example.test")

    private val home: File = createTestFolder("receptor-give-up")
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    private fun ApplicationTestBuilder.relayAnswering(status: HttpStatusCode, requests: MutableList<String?>) {
        routing {
            delete("/v1/phone") {
                requests += call.request.headers["Authorization"]
                call.respond(status)
            }
        }
    }

    private fun ApplicationTestBuilder.link(store: HostedEnrolmentStore, failures: MutableList<String> = mutableListOf()) =
        HostedLink(relay, HostedEnrolPass.SignIn(grantedSignInForTest), store, buildTestGatewayLink(home, scope), scope, recordFailure = { failures += it }, client = createClient {})

    @Test fun `giving up deletes the address with the phone's secret and forgets the enrolment`() = testApplication {
        val requests = mutableListOf<String?>()
        relayAnswering(HttpStatusCode.NoContent, requests)
        val store = MemoryHostedStore(enrolment)
        val link = link(store)
        link.giveUp(request)
        assertEquals(listOf<String?>("Bearer 0123456789ab.${"a".repeat(64)}"), requests)
        assertNull(store.saved)
        assertEquals(HostedLink.State.GivenUp, link.state.value)
        assertEquals(HostedGiveUpReport.Result.DONE to request, store.giveUp?.let { it.result to it.request })
        assertEquals(listOf("forget"), store.edits)
        assertEquals(request, store.giveUp?.request)
    }

    @Test fun `a relay that no longer knows the secret counts as given up`() = testApplication {
        relayAnswering(HttpStatusCode.Unauthorized, mutableListOf())
        val store = MemoryHostedStore(enrolment)
        val link = link(store)
        link.giveUp(request)
        assertNull(store.saved)
        assertEquals(HostedLink.State.GivenUp, link.state.value)
    }

    @Test fun `a relay error keeps the enrolment so the owner can try again`() = testApplication {
        relayAnswering(HttpStatusCode.InternalServerError, mutableListOf())
        val store = MemoryHostedStore(enrolment)
        val link = link(store)
        link.giveUp(request)
        assertEquals(enrolment, store.saved)
        assertEquals(HostedLink.State.Failed(HostedLink.GIVE_UP_FAILED), link.state.value)
        assertEquals(HostedGiveUpReport.Result.FAILED to request, store.giveUp?.let { it.result to it.request })
        assertEquals(listOf("give-up"), store.edits)
    }

    @Test fun `an unreachable relay keeps the enrolment and records one failure`() = testApplication {
        val store = MemoryHostedStore(enrolment.copy(control = "http://localhost"))
        val failures = mutableListOf<String>()
        val unreachable = HostedLink("http://127.0.0.1:9", HostedEnrolPass.SignIn(grantedSignInForTest), store, buildTestGatewayLink(home, scope), scope, recordFailure = { failures += it })
        store.saved = enrolment.copy(control = unreachable.control)
        unreachable.giveUp(request)
        assertEquals(enrolment.copy(control = unreachable.control), store.saved)
        assertEquals(listOf("Hosted address give-up failed"), failures)
        assertEquals(HostedLink.State.Failed(HostedLink.GIVE_UP_FAILED), unreachable.state.value)
    }

    @Test fun `with no enrolment there is nothing to delete`() = testApplication {
        val requests = mutableListOf<String?>()
        relayAnswering(HttpStatusCode.NoContent, requests)
        val link = link(MemoryHostedStore(null))
        link.giveUp(request)
        assertEquals(emptyList(), requests)
        assertEquals(HostedLink.State.GivenUp, link.state.value)
    }

    @Test fun `giving up without an active link deletes any stored enrolment and records done`() = testApplication {
        val requests = mutableListOf<String?>()
        relayAnswering(HttpStatusCode.NoContent, requests)
        val store = MemoryHostedStore(enrolment)
        val ok = HostedLink.giveUpWithoutLink(store, request, {}, createClient {})
        assertEquals(true, ok)
        assertEquals(listOf<String?>("Bearer 0123456789ab.${"a".repeat(64)}"), requests)
        assertNull(store.saved)
        assertEquals(HostedGiveUpReport.Result.DONE to request, store.giveUp?.let { it.result to it.request })
    }

    @Test fun `giving up without an active link and no enrolment immediately records done`() = testApplication {
        val store = MemoryHostedStore(null)
        val ok = HostedLink.giveUpWithoutLink(store, request, {}, createClient {})
        assertEquals(true, ok)
        assertEquals(HostedGiveUpReport.Result.DONE to request, store.giveUp?.let { it.result to it.request })
    }

    @Test fun `giving up without an active link keeps the enrolment and records failed when the relay fails`() = testApplication {
        relayAnswering(HttpStatusCode.InternalServerError, mutableListOf())
        val store = MemoryHostedStore(enrolment)
        val ok = HostedLink.giveUpWithoutLink(store, request, {}, createClient {})
        assertEquals(false, ok)
        assertEquals(enrolment, store.saved)
        assertEquals(HostedGiveUpReport.Result.FAILED to request, store.giveUp?.let { it.result to it.request })
    }
}
