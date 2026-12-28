package receptor.server.direct

import io.ktor.http.cio.parseRequest
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.writeStringUtf8
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import receptor.core.http.BodyLimit
import receptor.server.http.ReceivedBody
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PublicExchangeTest {
    @Test fun `a chunked body that is too large leaves the connection open to be read out`() = runBlocking {
        val request = assertNotNull(parseRequest(ByteReadChannel("POST /register HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\n")))
        val input = ByteChannel(autoFlush = true)
        val part = "x".repeat(BodyLimit.REGISTER.maxBytes.toInt() + 1)
        input.writeStringUtf8("fffff\r\n$part")
        val exchange = PublicExchange(request, input, ByteChannel(), assertNotNull(PublicPlaces(1, 1).enter {}))
        assertEquals<ReceivedBody>(ReceivedBody.TooLarge, exchange.receiveBody(BodyLimit.REGISTER))
        assertTrue(exchange.isBodyUnread)
        assertNull(input.closedCause)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun `an agent has longer to send its body than a stranger`() = runTest {
        suspend fun waitForBody(isAgent: Boolean): Long {
            val request = assertNotNull(parseRequest(ByteReadChannel("POST /register HTTP/1.1\r\nContent-Length: 9\r\n\r\n")))
            val exchange = PublicExchange(request, ByteChannel(), ByteChannel(), assertNotNull(PublicPlaces(1, 1).enter {}))
            if (isAgent) exchange.moveToAgents()
            val startedAt = currentTime
            assertFailsWith<TimeoutCancellationException> { exchange.receiveBody(BodyLimit.REGISTER) }
            return currentTime - startedAt
        }
        assertEquals(PublicExchange.STRANGER_BODY_TIMEOUT_MS, waitForBody(isAgent = false))
        assertEquals(PublicExchange.AGENT_BODY_TIMEOUT_MS, waitForBody(isAgent = true))
    }
}
