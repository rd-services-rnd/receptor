package receptor.server.http

import receptor.server.TemporaryHomes
import receptor.core.gateway.HostedEnrolment
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import io.ktor.server.websocket.webSocket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.protocol.ProtocolHealth
import receptor.core.protocol.ProtocolRelay
import receptor.core.update.UpdateFeedResult
import receptor.server.files.FileLinkRoute
import receptor.server.hosted.GatewayPath
import receptor.server.hosted.HostedEnrolPass
import receptor.server.hosted.HostedLink
import receptor.server.hosted.MemoryHostedStore
import receptor.server.hosted.buildTestGatewayLink
import receptor.server.hosted.grantedSignInForTest
import receptor.server.update.UpdateFeedClient
import java.util.Collections
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import io.ktor.client.plugins.websocket.WebSockets as ClientWebSockets
import io.ktor.server.websocket.WebSockets as ServerWebSockets

class ProtocolPhoneRoutesTest : TemporaryHomes() {
    private val gateway = ProtocolRelay.getSection("gateway")
    private val control = ProtocolRelay.getSection("control")
    private val updates = ProtocolRelay.getSection("updates")

    private val home = createTestFolder("receptor-protocol-routes")
    private val scope = CoroutineScope(Dispatchers.IO)

    @Test fun theRoutesThePhoneAnswersForTheRelayAreExactlyThoseInTheProtocolFile() {
        val kept = (GatewayPath.entries.map { it.method.value to it.path } + FileLinkRoute.entries.map { it.method.value to it.template }).toSet()
        assertEquals(ProtocolRelay.listCalls(gateway.getValue("phoneRoutes")), kept)
    }

    @Test fun theConnectionHealthRouteIsTheOneInTheProtocolFileAndTheRelayCallsIt() {
        val route = ProtocolHealth.getRoute()
        assertEquals(GatewayPath.HEALTH.method.value to GatewayPath.HEALTH.path, route)
        assertTrue(route in ProtocolRelay.listCalls(gateway.getValue("phoneRoutes")))
    }

    @Test fun theCallsThePhoneMakesToTheRelayAreExactlyThoseInTheProtocolFile() = testApplication {
        val made: MutableSet<Pair<String, String>> = Collections.synchronizedSet(mutableSetOf())
        application {
            install(ServerWebSockets)
            intercept(ApplicationCallPipeline.Setup) { made += call.request.httpMethod.value to call.request.path() }
        }
        routing {
            post("/v1/enrol") { call.respondText("""{"id":"0123456789ab","secret":"${"a".repeat(64)}","host":"0123456789ab.example.test"}""", ContentType.Application.Json) }
            webSocket("/v1/phone") { for (frame in incoming) Unit }
            delete("/v1/phone") { call.respond(HttpStatusCode.NoContent) }
            post("/v1/phone/link-code") { call.respond(HttpStatusCode.NotFound) }
        }
        val link = HostedLink("http://localhost", HostedEnrolPass.SignIn(grantedSignInForTest), MemoryHostedStore(null), buildTestGatewayLink(home, scope), scope, recordFailure = {}, client = createClient { install(ClientWebSockets) })
        link.start()
        withTimeout(10_000) { link.state.first { it is HostedLink.State.Asleep } }
        link.createLinkCode()
        link.giveUp(null)
        assertEquals(ProtocolRelay.listCalls(control.getValue("phoneCalls")), made.toSet())
    }

    @Test fun thePhoneReadsOnlyTheUpdateFeed() = testApplication {
        val made: MutableSet<Pair<String, String>> = Collections.synchronizedSet(mutableSetOf())
        application { intercept(ApplicationCallPipeline.Setup) { made += call.request.httpMethod.value to call.request.path() } }
        routing { get(UpdateFeedResult.LATEST_PATH) { call.respond(HttpStatusCode.NotFound) } }
        val enrolment = HostedEnrolment("http://localhost", "0123456789ab", "a".repeat(64), "0123456789ab.example.test")
        val link = HostedLink("http://localhost", HostedEnrolPass.SignIn(grantedSignInForTest), MemoryHostedStore(enrolment), buildTestGatewayLink(home, scope), scope, recordFailure = {}, client = createClient {})
        UpdateFeedClient(link) {}.findLatest()
        assertEquals(setOf("GET" to UpdateFeedResult.LATEST_PATH), made.toSet())
        assertTrue(ProtocolRelay.listCalls(updates.getValue("phoneCalls")).containsAll(made))
    }

    @Test fun theCloseCodeThatMeansTheRelayDeletedTheAddressIsTheOneInTheProtocolFile() {
        assertEquals(control.getValue("deletedCloseCode").jsonPrimitive.content.toInt(), HostedLink.RELAY_DELETED_CLOSE.toInt())
    }
}
