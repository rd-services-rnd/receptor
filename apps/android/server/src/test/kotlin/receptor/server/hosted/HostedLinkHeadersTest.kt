package receptor.server.hosted

import receptor.server.TemporaryHomes
import receptor.core.gateway.HostedEnrolment
import io.ktor.server.application.install
import io.ktor.server.testing.testApplication
import io.ktor.server.routing.routing
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.close
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.gateway.PhoneSocketHeaders
import receptor.core.protocol.ProtocolRelay
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import io.ktor.client.plugins.websocket.WebSockets as ClientWebSockets
import io.ktor.server.websocket.WebSockets as ServerWebSockets

class HostedLinkHeadersTest : TemporaryHomes() {
    private val relay = "http://localhost"
    private val enrolment = HostedEnrolment(relay, "0123456789ab", "a".repeat(64), "0123456789ab.example.test")
    private val home: File = createTestFolder("receptor-link-headers")
    private val scope = CoroutineScope(Dispatchers.IO)

    @Test fun `the phone's socket carries its platform, app version and device name in the headers the protocol file names`() = testApplication {
        val seen = CompletableDeferred<Map<String, String?>>()
        application { install(ServerWebSockets) }
        routing {
            webSocket("/v1/phone") {
                val names = ProtocolRelay.listTexts(ProtocolRelay.getSection("control").getValue("phoneSocketHeaders")) +
                    ProtocolRelay.getSection("pushWake").getValue("platformHeader").jsonPrimitive.content
                seen.complete(names.associateWith { call.request.headers[it] })
                close(CloseReason(HostedLink.RELAY_DELETED_CLOSE, "deleted"))
            }
        }
        val headers = PhoneSocketHeaders.of("0.3.975", "Pixel 9")
        val link = HostedLink(
            relay, HostedEnrolPass.SignIn(grantedSignInForTest), MemoryHostedStore(enrolment), buildTestGatewayLink(home, scope), scope,
            recordFailure = {}, client = createClient { install(ClientWebSockets) }, socketHeaders = headers,
        )
        link.start()
        try {
            assertEquals(
                mapOf(PhoneSocketHeaders.PLATFORM to PhoneSocketHeaders.ANDROID, PhoneSocketHeaders.APP_VERSION to "0.3.975", PhoneSocketHeaders.DEVICE_NAME to "Pixel 9"),
                withTimeout(10_000) { seen.await() },
            )
        } finally {
            link.stop()
        }
    }
}
