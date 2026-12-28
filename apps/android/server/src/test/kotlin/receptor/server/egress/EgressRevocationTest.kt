package receptor.server.egress

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import receptor.core.sandbox.SandboxSlot
import java.net.Socket
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EgressRevocationTest {
    @Test fun revocationClosesAnOpenHandshakeAndRefusesQueuedSockets() = runBlocking {
        val policy = EgressPolicyClient.Closed
        val handler = EgressProxyHandler(policy, EgressTracker(policy, {}), {})
        EgressProxyFixture.withProxyPair(handler, SandboxSlot.OFFLINE1) { socket ->
            socket.getOutputStream().write(byteArrayOf(5, 1, 0))
            assertEquals(5, socket.getInputStream().read())
            assertEquals(0, socket.getInputStream().read())
            handler.revoke()
            assertEquals(-1, socket.getInputStream().read())
        }
        EgressProxyFixture.withProxyPair(handler, SandboxSlot.OFFLINE1) { socket ->
            assertEquals(-1, socket.getInputStream().read())
        }
    }

    @Test fun revokedConnectionCancelsPendingAskAndCannotAcquireAnUpstream() = runBlocking {
        val connections = ActiveEgressConnections {}
        val waiting = async(Dispatchers.IO) { kotlinx.coroutines.awaitCancellation() }
        EgressProxyFixture.withProxyPair(
            EgressProxyHandler(EgressPolicyClient.Closed, EgressTracker(EgressPolicyClient.Closed, {}), {}),
            SandboxSlot.OFFLINE1,
        ) { socket ->
            val entry = connections.register(SandboxSlot.OFFLINE1, SocketEgressClientConnection(socket))
            assertTrue(entry.setPendingAsk(waiting))
            connections.revoke()
            assertTrue(waiting.isCancelled)
            val upstream = Socket()
            assertFalse(entry.attachUpstream(upstream))
            assertTrue(upstream.isClosed)
        }
    }
}
