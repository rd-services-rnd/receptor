package receptor.server.egress

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import receptor.core.policy.InternetAccess
import receptor.core.sandbox.SandboxSlot
import receptor.core.wire.EgressAskOutcome
import receptor.core.wire.EgressPolicyReply
import receptor.server.egress.EgressProxyFixture.patterns
import receptor.server.egress.EgressProxyFixture.socks5ConnectCode
import receptor.server.egress.EgressProxyFixture.withProxyPair
import java.util.concurrent.atomic.AtomicInteger

class PendingSiteAsksTest {
    @Test
    fun `only two sites from one sandbox are asked at once and the rest wait their turn`() = runTest {
        val asks = PendingSiteAsks()
        val answer = CompletableDeferred<EgressAskOutcome>()
        val asked = mutableListOf<String>()
        val waiting = patterns("a.example", "b.example", "c.example", "d.example").map { site ->
            async { asks.askOncePerSite(SandboxSlot.OFFLINE1, site) { asked += site.canonical; answer.await() } }
        }
        runCurrent()
        assertEquals(2, asked.size)

        answer.complete(EgressAskOutcome.DECLINED)
        assertEquals(List(4) { EgressAskOutcome.DECLINED }, waiting.awaitAll())
        assertEquals(4, asked.size)
    }

    @Test
    fun `another sandbox still gets its request through`() = runTest {
        val asks = PendingSiteAsks()
        val never = CompletableDeferred<EgressAskOutcome>()
        val stuck = patterns("a.example", "b.example", "c.example").map { site ->
            async { asks.askOncePerSite(SandboxSlot.OFFLINE1, site) { never.await() } }
        }
        runCurrent()
        val site = patterns("a.example").single()
        assertEquals(EgressAskOutcome.ALLOWED, asks.askOncePerSite(SandboxSlot.OFFLINE2, site) { EgressAskOutcome.ALLOWED })
        stuck.forEach { it.cancelAndJoin() }
    }

    @Test
    fun `a cancelled request gives its place to the next site`() = runTest {
        val asks = PendingSiteAsks()
        val never = CompletableDeferred<EgressAskOutcome>()
        val stuck = patterns("a.example", "b.example").map { site ->
            async { asks.askOncePerSite(SandboxSlot.OFFLINE1, site) { never.await() } }
        }
        val next = async { asks.askOncePerSite(SandboxSlot.OFFLINE1, patterns("c.example").single()) { EgressAskOutcome.ALLOWED } }
        runCurrent()
        stuck.first().cancelAndJoin()
        assertEquals(EgressAskOutcome.ALLOWED, next.await())
        stuck.last().cancelAndJoin()
    }

    @Test
    fun `connections to one new site share one request`() = runBlocking {
        val open = AtomicInteger(0)
        val policy = object : EgressPolicyClient by EgressPolicyClient.Closed {
            val lookups = AtomicInteger(0)
            override suspend fun fetchPolicy(slot: SandboxSlot, uid: Int): EgressPolicyReply {
                lookups.incrementAndGet()
                return EgressPolicyReply.build(InternetAccess.ALLOWED_SITES, emptyList(), emptyList(), "asgn-1", "Owner")
            }
            override suspend fun askSite(slot: SandboxSlot, uid: Int, host: String, port: Int, command: String?, callId: String?): EgressAskOutcome {
                open.incrementAndGet()
                while (lookups.get() < CONNECTIONS) delay(5)
                delay(100)
                return EgressAskOutcome.DECLINED
            }
        }
        val handler = EgressProxyHandler(policy, EgressTracker(policy, {}), {})
        val codes = List(CONNECTIONS) {
            async(Dispatchers.IO) { withProxyPair(handler, SandboxSlot.OFFLINE1) { socks5ConnectCode(it, "new.example", 443) } }
        }.awaitAll()
        assertEquals(List(CONNECTIONS) { Socks5Wire.REPLY_NOT_ALLOWED }, codes)
        assertEquals(1, open.get())
    }

    private companion object {
        const val CONNECTIONS = 5
    }
}
