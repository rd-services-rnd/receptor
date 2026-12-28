package app.receptor.sandbox

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import receptor.core.wire.Wire
import receptor.shell.ProcessStat
import receptor.shell.RunAttribution
import receptor.shell.RunProcess
import java.io.Closeable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CodeRunBridgeTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val failures = mutableListOf<String>()
    private val myUid = 10_301

    @AfterTest fun tearDown() {
        scope.cancel()
    }

    private class FakeSocket : Closeable {
        val closed = AtomicInteger(0)
        val errors = mutableListOf<String>()

        override fun close() {
            closed.incrementAndGet()
        }
    }

    private class FakeDup : Closeable {
        val closed = AtomicInteger(0)

        override fun close() {
            closed.incrementAndGet()
        }
    }

    private fun stat(pid: Int, sid: Int, start: Long) = ProcessStat(pid, 'S', sid, sid, sid, start)

    @Test fun forwardsVerifiedPeerAndRefusesCrossRunPeerWithoutCallingAttach() = runBlocking {
        val table = mapOf(
            100 to stat(100, 100, 1_000L),
            101 to stat(101, 100, 1_010L),
            200 to stat(200, 200, 1_002L),
        )
        val forwarded = AtomicInteger(0)
        val dups = mutableListOf<FakeDup>()
        val bridge = CodeRunBridgeCore<FakeSocket, FakeDup>(
            scope = scope,
            socketName = "app.receptor.sandbox.offline1.run.abc",
            attribution = RunAttribution(myUid, readStat = table::get),
            dupDescriptor = { FakeDup().also(dups::add) },
            openCommand = { forwarded.incrementAndGet(); true },
            writeUnavailable = { socket, message -> socket.errors += message },
            stopListener = {},
            unlinkDeath = {},
            recordFailure = { synchronized(failures) { failures += it } },
        )
        val binding = bridge.toRunBinding()
        assertEquals(mapOf(Wire.SOCKET_VARIABLE to "@app.receptor.sandbox.offline1.run.abc"), binding.extraVariables)
        assertTrue(binding.cancelOnStreamLoss)
        binding.onProcessStarted(RunProcess(100, 1_000L, isOwnSession = true))

        val ownSocket = FakeSocket()
        bridge.handleAccepted(myUid, 101, ownSocket)
        assertEquals(1, forwarded.get())
        assertEquals(emptyList(), ownSocket.errors)
        assertEquals(1, ownSocket.closed.get())
        assertEquals(1, dups.single().closed.get())

        val foreignSocket = FakeSocket()
        bridge.handleAccepted(myUid, 200, foreignSocket)
        assertEquals(1, forwarded.get())
        assertEquals(emptyList(), foreignSocket.errors)
        assertEquals(1, foreignSocket.closed.get())

        val wrongUidSocket = FakeSocket()
        bridge.handleAccepted(myUid + 1, 101, wrongUidSocket)
        assertEquals(1, forwarded.get())
        assertEquals(1, wrongUidSocket.closed.get())
        bridge.close()
    }

    @Test fun writesUnavailableOnAttachRefusalAndOnAttachTimeout() = runBlocking {
        val table = mapOf(100 to stat(100, 100, 1_000L))
        val released = CountDownLatch(1)
        var shouldHang = false
        val dups = mutableListOf<FakeDup>()
        val bridge = CodeRunBridgeCore<FakeSocket, FakeDup>(
            scope = scope,
            socketName = "app.receptor.sandbox.offline1.run.xyz",
            attribution = RunAttribution(myUid, readStat = table::get),
            dupDescriptor = { FakeDup().also(dups::add) },
            openCommand = {
                if (shouldHang) released.await(5, TimeUnit.SECONDS)
                false
            },
            writeUnavailable = { socket, message -> socket.errors += message },
            stopListener = {},
            unlinkDeath = {},
            attachTimeoutMs = 80L,
            recordFailure = { synchronized(failures) { failures += it } },
        )
        bridge.toRunBinding().onProcessStarted(RunProcess(100, 1_000L, isOwnSession = true))

        val refusedSocket = FakeSocket()
        bridge.handleAccepted(myUid, 100, refusedSocket)
        assertEquals(listOf(CodeRunBridgeCore.ATTACH_REFUSED_MESSAGE), refusedSocket.errors)
        assertEquals(1, refusedSocket.closed.get())
        assertEquals(1, dups[0].closed.get())

        shouldHang = true
        val timedOutSocket = FakeSocket()
        bridge.handleAccepted(myUid, 100, timedOutSocket)
        assertEquals(listOf(CodeRunBridgeCore.ATTACH_REFUSED_MESSAGE), timedOutSocket.errors)
        assertEquals(1, timedOutSocket.closed.get())
        released.countDown()
        val deadline = System.currentTimeMillis() + 2_000L
        while (dups[1].closed.get() == 0 && System.currentTimeMillis() < deadline) Thread.sleep(10)
        assertEquals(1, dups[1].closed.get())
        bridge.close()
    }

    @Test fun hostDeathCancelsRunClosesListenerAndUnlinksOnce() {
        val stops = AtomicInteger(0)
        val unlinks = AtomicInteger(0)
        val cancelled = AtomicBoolean(false)
        val bridge = CodeRunBridgeCore<FakeSocket, FakeDup>(
            scope = scope,
            socketName = "app.receptor.sandbox.offline1.run.dead",
            attribution = RunAttribution(myUid, readStat = { null }),
            dupDescriptor = { FakeDup() },
            openCommand = { true },
            writeUnavailable = { _, _ -> },
            stopListener = { stops.incrementAndGet() },
            unlinkDeath = { unlinks.incrementAndGet() },
            recordFailure = {},
        )
        bridge.toRunBinding().onControlReady { cancelled.set(true) }

        bridge.onHostDied()
        bridge.close()

        assertTrue(cancelled.get())
        assertFalse(bridge.attribution.isLive)
        assertEquals(1, stops.get())
        assertEquals(1, unlinks.get())
    }

    @Test fun hostDeathBeforeControlReadyStillCancelsAsSoonAsControlArrives() {
        val cancelled = AtomicBoolean(false)
        val bridge = CodeRunBridgeCore<FakeSocket, FakeDup>(
            scope = scope,
            socketName = "app.receptor.sandbox.offline1.run.early",
            attribution = RunAttribution(myUid, readStat = { null }),
            dupDescriptor = { FakeDup() },
            openCommand = { true },
            writeUnavailable = { _, _ -> },
            stopListener = {},
            unlinkDeath = {},
            recordFailure = {},
        )
        bridge.onHostDied()
        bridge.toRunBinding().onControlReady { cancelled.set(true) }
        assertTrue(cancelled.get())
    }
}
