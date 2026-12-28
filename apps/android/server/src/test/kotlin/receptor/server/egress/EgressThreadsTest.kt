package receptor.server.egress

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Test
import receptor.core.sandbox.SandboxEgress
import receptor.core.sandbox.SandboxSlot
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.concurrent.CountDownLatch

class EgressThreadsTest {
    private class SilentConnection(private val waiting: CountDownLatch, private val released: CountDownLatch) : EgressClientConnection {
        override val input = object : InputStream() {
            override fun read(): Int {
                waiting.countDown()
                released.await()
                return -1
            }
        }
        override val output = ByteArrayOutputStream()
        override fun shutdownOutput() = Unit
        override fun setSoTimeout(timeoutMs: Int) = Unit
        override fun close() = Unit
    }

    @Test
    fun oneSandboxFullOfSilentConnectionsLeavesTheSharedThreadsFree() = runBlocking {
        val handler = EgressProxyHandler(EgressPolicyClient.Closed, EgressTracker(EgressPolicyClient.Closed, {}), {})
        val waiting = CountDownLatch(SandboxEgress.MAX_CONNECTIONS_PER_SLOT)
        val released = CountDownLatch(1)
        repeat(SandboxEgress.MAX_CONNECTIONS_PER_SLOT) {
            launch { handler.handle(SandboxSlot.OFFLINE1, 10288, SilentConnection(waiting, released)) }
        }
        try {
            withContext(Dispatchers.Default) { waiting.await() }
            val answer = async(Dispatchers.IO) { "answered" }
            assertEquals("answered", withTimeoutOrNull(5_000) { answer.await() })
        } finally {
            released.countDown()
        }
    }
}
