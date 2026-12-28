package receptor.server.http

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import receptor.core.auth.SignInSource
import receptor.core.http.BodyLimit
import receptor.core.remote.NarrowResult
import receptor.core.wire.BrokerRequest
import receptor.server.hosted.EnrolledPhone
import kotlin.test.Test
import kotlin.test.assertEquals

class NarrowRouteTest {
    private class FakeExchange(private val body: String) : HttpExchange {
        val replies = mutableListOf<HttpReply>()
        override fun header(name: String): String? = null
        override fun queryParameters(): Map<String, String> = emptyMap()
        override fun source(): SignInSource = SignInSource.GATEWAY
        override suspend fun receiveBody(limit: BodyLimit): ReceivedBody = ReceivedBody.Text(body)
        override suspend fun respond(reply: HttpReply) { replies += reply }
        override suspend fun respondEventStream(write: suspend (send: suspend (JsonObject) -> Unit) -> Unit) = error("No event stream here")
    }

    @Test fun `with an unreadable enrolled phone id, each narrowing is refused with one log line and the broker is never asked`() = runBlocking {
        val signature = "A".repeat(85) + "Q"
        val asked = mutableListOf<BrokerRequest.Narrow>()
        val log = mutableListOf<String>()
        repeat(2) {
            val exchange = FakeExchange("""{"seq":5,"kind":"pause","ref":"","signature":"$signature"}""")
            answerNarrow({ asked += it; NarrowResult.APPLIED }, EnrolledPhone.Unreadable, log::add, exchange)
            assertEquals(listOf<HttpReply>(HttpReply.Json(200, NarrowResult.REFUSED.toWire(), NO_STORE_HEADERS)), exchange.replies)
        }
        assertEquals(emptyList(), asked)
        assertEquals(List(2) { "Remote narrowing refused: enrolled phone id unreadable" }, log)
    }
}
