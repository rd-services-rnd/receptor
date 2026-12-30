package receptor.server.hosted

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpSend
import io.ktor.client.plugins.plugin
import io.ktor.http.ContentType
import io.ktor.http.URLProtocol
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import receptor.server.TemporaryHomes
import receptor.core.ReceptorJson
import receptor.core.gateway.GatewaySignIn
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class HostedEnrolKindTest : TemporaryHomes() {
    private val home: File = createTestFolder("receptor-enrol-kind")
    private val scope = CoroutineScope(Dispatchers.IO)
    private val granted = grantedSignInForTest

    private fun firstEnrolBody(pass: HostedEnrolPass): JsonObject {
        val bodies = Channel<String>(Channel.UNLIMITED)
        lateinit var body: JsonObject
        testApplication {
            routing {
                post("/v1/enrol") {
                    bodies.send(call.receiveText())
                    call.respondText("""{"error":"forbidden"}""", status = HttpStatusCode.Forbidden)
                }
            }
            val link = HostedLink("http://localhost", pass, MemoryHostedStore(null), buildTestGatewayLink(home, scope), scope, recordFailure = {}, client = createClient {})
            link.start()
            try {
                body = ReceptorJson.parseToJsonElement(withTimeout(10_000) { bodies.receive() }).jsonObject
            } finally {
                link.stop()
            }
        }
        return body
    }

    @Test fun `a phone enrols with its sign-in grant and verifier and says it can join connected apps`() {
        assertEquals(
            ReceptorJson.parseToJsonElement("""{"kind":"gateway","grant":"${granted.grant.value}","verifier":"${granted.verifier}","joinsAgents":true}"""),
            firstEnrolBody(HostedEnrolPass.SignIn(granted)),
        )
    }

    @Test fun `with no grant, nothing enrols and the link stays off`() {
        assertEquals(HostedEnrolPass.None, HostedEnrolPass.ofSignIn(GatewaySignIn.start(granted.verifier, 1L)))
        assertEquals(HostedEnrolPass.None, HostedEnrolPass.ofSignIn(GatewaySignIn.None))
        var enrolments = 0
        testApplication {
            routing { post("/v1/enrol") { enrolments++ } }
            val link = HostedLink("http://localhost", HostedEnrolPass.None, MemoryHostedStore(null), buildTestGatewayLink(home, scope), scope, recordFailure = {}, client = createClient {})
            link.start()
            delay(500)
            assertEquals(HostedLink.State.Off, link.state.value)
            link.stop()
        }
        assertEquals(0, enrolments)
    }

    @Test fun `a refused sign-in grant stops the link with a sign-in message and isn't retried`() {
        for (error in listOf("sign_in_again", "sign_in_required")) {
            var enrolments = 0
            val failures = mutableListOf<String>()
            val store = MemoryHostedStore(null)
            testApplication {
                routing {
                    post("/v1/enrol") {
                        enrolments++
                        call.respondText("""{"error":"$error"}""", ContentType.Application.Json, HttpStatusCode.Forbidden)
                    }
                }
                val link = HostedLink("http://localhost", HostedEnrolPass.SignIn(granted), store, buildTestGatewayLink(home, scope), scope, recordFailure = { failures += it }, client = createClient {})
                link.start()
                withTimeout(10_000) { while (link.state.value !is HostedLink.State.Failed) delay(20) }
                delay(2_500)
                assertEquals(HostedLink.State.Failed(HostedEnrolmentReply.SIGN_IN_AGAIN), link.state.value)
                link.stop()
            }
            assertEquals(1, enrolments, error)
            assertEquals(null, store.saved)
            assertEquals(listOf("Hosted enrolment sign-in refused"), failures)
        }
    }

    @Test fun `a phone goes straight to its socket after enrolling, without waiting for its own host`() {
        val events = Channel<String>(Channel.UNLIMITED)
        testApplication {
            routing {
                post("/v1/enrol") {
                    events.send("enrol")
                    call.respondText("""{"id":"0123456789ab","secret":"${"a".repeat(64)}","host":"0123456789ab.example.test"}""", ContentType.Application.Json)
                }
                get("/") { events.send("host-check"); call.respondText("ok") }
            }
            val link = HostedLink("relay.example.test", HostedEnrolPass.SignIn(granted), MemoryHostedStore(null), buildTestGatewayLink(home, scope), scope, recordFailure = { events.trySend(it) }, client = createClient {}.also(::sendEveryHostToTestServer))
            link.start()
            try {
                assertEquals("enrol", withTimeout(10_000) { events.receive() })
                assertEquals("Hosted connection failed", withTimeout(10_000) { events.receive() })
            } finally {
                link.stop()
            }
        }
    }

    private fun sendEveryHostToTestServer(client: HttpClient) {
        client.plugin(HttpSend).intercept { request ->
            request.url.protocol = URLProtocol.HTTP
            request.url.host = "localhost"
            request.url.port = URLProtocol.HTTP.defaultPort
            execute(request)
        }
    }
}
