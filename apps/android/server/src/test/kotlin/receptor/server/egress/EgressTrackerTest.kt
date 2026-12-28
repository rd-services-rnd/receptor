package receptor.server.egress

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import receptor.core.audit.NetReachedDetail
import receptor.core.net.EgressBlockReason
import receptor.core.sandbox.SandboxSlot
import receptor.core.wire.EgressAskOutcome
import receptor.core.wire.EgressPolicyReply
import receptor.core.wire.EgressReportPayload
import java.util.Collections
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit

class EgressTrackerTest {
    @Test
    fun aggregatesReachedHostsCapsOverflowAndDeduplicatesBlockedTries() = runBlocking {
        val reports = CopyOnWriteArrayList<EgressReportPayload>()
        val tracker = EgressTracker(RecordingClient(reports), {})
        val run = tracker.beginRun(SandboxSlot.OFFLINE1, "curl loop")

        tracker.recordReached(SandboxSlot.OFFLINE1, "asgn-1", "api.github.com", 100, 400)
        tracker.recordReached(SandboxSlot.OFFLINE1, "asgn-1", "api.github.com", 50, 100)
        for (i in 1..25) {
            tracker.recordReached(SandboxSlot.OFFLINE1, "asgn-1", "host$i.example", 10, 20)
        }
        repeat(50) {
            tracker.recordBlocked(SandboxSlot.OFFLINE1, "asgn-1", "flood.example", 443, EgressBlockReason.ON_BLOCKED_LIST, "Owner")
        }

        val footers = run.finishAndReport()
        assertEquals(listOf("[receptor: blocked flood.example: on Owner's blocked sites (50 tries)]"), footers)
        assertEquals(listOf("api.github.com") + (1..25).map { "host$it.example" }, reports.flatMap { it.reached }.map { it.host })
        assertEquals(listOf(0, 0), reports.map { it.reachedMore })
        assertEquals(150L, reports.first().reached.first().up)
        assertEquals(500L, reports.first().reached.first().down)
        val payload = reports.last()
        assertEquals(1, payload.blocked.size)
        assertEquals(50, payload.blocked.single().tries)
    }

    @Test
    fun blockedSitesNeverHideASiteThatWasReached() = runBlocking {
        val reports = CopyOnWriteArrayList<EgressReportPayload>()
        val tracker = EgressTracker(RecordingClient(reports), {})
        val run = tracker.beginRun(SandboxSlot.OFFLINE1, "curl burst")
        for (i in 1..20) {
            tracker.recordReached(SandboxSlot.OFFLINE1, "asgn-1", "ok$i.example", 10, 20)
        }
        for (i in 1..NetReachedDetail.MAX_HOSTS) {
            tracker.recordBlocked(SandboxSlot.OFFLINE1, "asgn-1", "blocked$i.example", 443, EgressBlockReason.NOT_ALLOWED, "Owner")
        }
        run.finishAndReport()
        val payload = reports.single()
        assertEquals((1..NetReachedDetail.MAX_HOSTS).map { "blocked$it.example" }, payload.blocked.map { it.host })
        assertEquals((1..20).map { "ok$it.example" }, payload.reached.map { it.host })
    }

    @Test
    fun `blocked sites past the limit are never counted as reached`() = runBlocking {
        val reports = CopyOnWriteArrayList<EgressReportPayload>()
        val tracker = EgressTracker(RecordingClient(reports), {})
        val run = tracker.beginRun(SandboxSlot.OFFLINE1, "curl many")
        for (i in 1..NetReachedDetail.MAX_HOSTS + 3) {
            tracker.recordBlocked(SandboxSlot.OFFLINE1, "asgn-1", "blocked$i.example", 443, EgressBlockReason.NOT_ALLOWED, "Owner")
        }
        run.finishAndReport()
        val payload = reports.single()
        assertEquals((1..NetReachedDetail.MAX_HOSTS).map { "blocked$it.example" }, payload.blocked.map { it.host })
        assertTrue(payload.reached.isEmpty())
        assertEquals(0, payload.reachedMore)
    }

    @Test
    fun backgroundJobFlushesPeriodicallyAndOnEnd() = runBlocking {
        val reports = CopyOnWriteArrayList<EgressReportPayload>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val tracker = EgressTracker(RecordingClient(reports), {}, backgroundFlushIntervalMs = 50L)
            val handle = tracker.beginBackground(SandboxSlot.OFFLINE2, "long-job", scope)
            tracker.recordReached(SandboxSlot.OFFLINE2, "asgn-2", "example.com", 10, 20)
            delay(130L)
            assertTrue(reports.isNotEmpty())
            tracker.recordReached(SandboxSlot.OFFLINE2, "asgn-2", "example.org", 30, 40)
            handle.finishAndReport()
            assertTrue(reports.any { r -> r.reached.any { it.host == "example.org" } })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `finishing a run while a transfer is recorded reports every transfer`() = runBlocking {
        val reports = Collections.synchronizedList(mutableListOf<EgressReportPayload>())
        val tracker = EgressTracker(RecordingClient(reports), {})
        val slot = SandboxSlot.OFFLINE1
        val attempts = 2_000
        val writers = 8
        val barrier = CyclicBarrier(writers + 1)
        val recorders = List(writers) {
            launch(Dispatchers.IO) {
                repeat(attempts) {
                    barrier.await(5, TimeUnit.SECONDS)
                    tracker.recordReached(slot, "assignment", "example.test", 1, 0)
                    barrier.await(5, TimeUnit.SECONDS)
                }
            }
        }
        repeat(attempts) {
            val run = tracker.beginRun(slot, "read")
            barrier.await(5, TimeUnit.SECONDS)
            run.finishAndReport()
            barrier.await(5, TimeUnit.SECONDS)
        }
        recorders.forEach { it.join() }
        assertEquals(attempts.toLong() * writers, reports.sumOf { it.reached.sumOf { host -> host.up } })
    }

    @Test
    fun `overlapping runs record a transfer without guessing its command`() = runBlocking {
        val reports = CopyOnWriteArrayList<EgressReportPayload>()
        val tracker = EgressTracker(RecordingClient(reports), {})
        val slot = SandboxSlot.OFFLINE1
        val first = tracker.beginBackground(slot, "first command", this)
        val second = tracker.beginRun(slot, "second command")
        val command = tracker.currentCommand(slot)
        try {
            tracker.recordReached(slot, "assignment", "example.test", 10, 20)
        } finally {
            second.finishAndReport()
            first.finishAndReport()
        }
        assertNull(command)
        assertNull(reports.single().command)
        assertEquals("example.test", reports.single().reached.single().host)
    }

    private class RecordingClient(private val reports: MutableList<EgressReportPayload>) : EgressPolicyClient {
        override suspend fun fetchPolicy(slot: SandboxSlot, uid: Int): EgressPolicyReply = EgressPolicyReply.CLOSED

        override suspend fun askSite(slot: SandboxSlot, uid: Int, host: String, port: Int, command: String?, callId: String?): EgressAskOutcome =
            EgressAskOutcome.UNAVAILABLE

        override suspend fun report(payload: EgressReportPayload) {
            reports += payload
        }
    }
}
