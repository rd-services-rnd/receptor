package receptor.server.egress

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import receptor.core.net.EgressBlockReason
import receptor.core.policy.InternetAccess
import receptor.core.sandbox.SandboxSlot
import receptor.core.wire.EgressAskOutcome
import receptor.core.wire.EgressPolicyReply
import receptor.core.wire.EgressReportPayload
import receptor.server.egress.EgressProxyFixture.FakePolicyClient
import receptor.server.egress.EgressProxyFixture.patterns
import receptor.server.egress.EgressProxyFixture.publicIp
import receptor.server.egress.EgressProxyFixture.socks5Connect
import receptor.server.egress.EgressProxyFixture.socks5ConnectCode
import receptor.server.egress.EgressProxyFixture.withProxyPair
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class EgressProxyHandlerTest {
    @Test
    fun allowedHttpRequestRelaysWithHalfCloseAndCountsBytes() = runBlocking {
        val reports = CopyOnWriteArrayList<EgressReportPayload>()
        val client = FakePolicyClient(
            policy = EgressPolicyReply.build(InternetAccess.ALLOWED_SITES, patterns("example.com"), emptyList(), "asgn-1", "Owner"),
            reports = reports,
        )
        val tracker = EgressTracker(client, {})
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { srv ->
            val upstreamJob = async(Dispatchers.IO) {
                srv.accept().use { sock ->
                    val received = sock.getInputStream().readBytes()
                    sock.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nhi".toByteArray())
                    sock.getOutputStream().flush()
                    String(received, Charsets.ISO_8859_1)
                }
            }
            val handler = EgressProxyHandler(
                policyClient = client,
                tracker = tracker,
                recordFailure = {},
                dnsResolve = { listOf(publicIp) },
                dial = { _, _, _ -> Socket(InetAddress.getLoopbackAddress(), srv.localPort) },
            )
            val run = tracker.beginRun(SandboxSlot.OFFLINE1, "curl http://example.com/")
            val response = withProxyPair(handler, SandboxSlot.OFFLINE1) { sock ->
                socks5Connect(sock, "example.com", 80)
                sock.getOutputStream().write("GET / HTTP/1.1\r\nHost: example.com\r\n\r\n".toByteArray())
                sock.getOutputStream().flush()
                sock.shutdownOutput()
                String(sock.getInputStream().readBytes(), Charsets.ISO_8859_1)
            }
            assertTrue(response.endsWith("hi"))
            assertTrue(upstreamJob.await().startsWith("GET / HTTP/1.1"))
            val footers = run.finishAndReport()
            assertTrue(footers.isEmpty())
            assertEquals("example.com", reports.single().reached.single().host)
            assertTrue(reports.single().reached.single().up > 0)
            assertTrue(reports.single().reached.single().down > 0)
        }
    }

    @Test
    fun blockedListSiteIsRefusedImmediatelyWithoutAskingOrDialing() = runBlocking {
        val reports = CopyOnWriteArrayList<EgressReportPayload>()
        val dialCount = AtomicInteger(0)
        val client = FakePolicyClient(
            policy = EgressPolicyReply.build(InternetAccess.ALLOWED_SITES, emptyList(), patterns("evil.example"), "asgn-1", "Owner"),
            reports = reports,
        )
        val tracker = EgressTracker(client, {})
        val handler = EgressProxyHandler(
            policyClient = client,
            tracker = tracker,
            recordFailure = {},
            dnsResolve = { listOf(publicIp) },
            dial = { _, _, _ -> dialCount.incrementAndGet(); error("must not dial") },
        )
        val run = tracker.beginRun(SandboxSlot.OFFLINE1, "curl https://evil.example/")
        val code = withProxyPair(handler, SandboxSlot.OFFLINE1) { socks5ConnectCode(it, "evil.example", 443) }
        assertEquals(Socks5Wire.REPLY_NOT_ALLOWED, code)
        assertEquals(0, client.askCount.get())
        assertEquals(0, dialCount.get())
        val footers = run.finishAndReport()
        assertEquals(listOf("[receptor: blocked evil.example: on Owner's blocked sites]"), footers)
        assertEquals(EgressBlockReason.ON_BLOCKED_LIST.key, reports.single().blocked.single().reason)
    }

    @Test
    fun unknownSiteAsksOwnerAndRefusesWhenDeclined() = runBlocking {
        val reports = CopyOnWriteArrayList<EgressReportPayload>()
        val dialCount = AtomicInteger(0)
        val client = FakePolicyClient(
            policy = EgressPolicyReply.build(InternetAccess.ALLOWED_SITES, emptyList(), emptyList(), "asgn-1", "Owner"),
            askOutcome = EgressAskOutcome.DECLINED,
            reports = reports,
        )
        val tracker = EgressTracker(client, {})
        val handler = EgressProxyHandler(
            policyClient = client,
            tracker = tracker,
            recordFailure = {},
            dnsResolve = { listOf(publicIp) },
            dial = { _, _, _ -> dialCount.incrementAndGet(); error("must not dial") },
        )
        val run = tracker.beginRun(SandboxSlot.OFFLINE1, "curl https://new.example/")
        val code = withProxyPair(handler, SandboxSlot.OFFLINE1) { socks5ConnectCode(it, "new.example", 443) }
        assertEquals(Socks5Wire.REPLY_NOT_ALLOWED, code)
        assertEquals(1, client.askCount.get())
        assertEquals(0, dialCount.get())
        val footers = run.finishAndReport()
        assertEquals(listOf("[receptor: blocked new.example: Owner declined]"), footers)
        assertEquals(EgressBlockReason.DECLINED.key, reports.single().blocked.single().reason)
    }

    @Test
    fun `approval is refused when policy changes while the owner is asked`() = runBlocking {
        val host = "example.test"
        val policy = EgressPolicyReply.build(InternetAccess.ALLOWED_SITES, emptyList(), emptyList(), "assignment", "Owner")
        val changedPolicies = listOf(
            policy.copy(blocked = listOf(host)),
            policy.copy(internet = InternetAccess.OFF.key),
            policy.copy(assignment = "another-assignment", allowed = listOf(host)),
        )
        for (changedPolicy in changedPolicies) {
            val client = FakePolicyClient(policy, EgressAskOutcome.ALLOWED, policyAfterAsk = changedPolicy)
            val handler = EgressProxyHandler(
                policyClient = client,
                tracker = EgressTracker(client, {}),
                recordFailure = {},
                dnsResolve = { listOf(publicIp) },
            )
            val code = withProxyPair(handler, SandboxSlot.OFFLINE1) { socks5ConnectCode(it, host, 443) }
            assertEquals(Socks5Wire.REPLY_NOT_ALLOWED, code)
            assertEquals(1, client.askCount.get())
        }
    }

    @Test
    fun unknownSiteAllowedByOwnerProceedsToUpstream() = runBlocking {
        val reports = CopyOnWriteArrayList<EgressReportPayload>()
        val client = FakePolicyClient(
            policy = EgressPolicyReply.build(InternetAccess.ALLOWED_SITES, emptyList(), emptyList(), "asgn-1", "Owner"),
            askOutcome = EgressAskOutcome.ALLOWED,
            reports = reports,
            policyAfterAsk = EgressPolicyReply.build(InternetAccess.ALLOWED_SITES, patterns("fresh.example"), emptyList(), "asgn-1", "Owner"),
        )
        val tracker = EgressTracker(client, {})
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { srv ->
            val job = async(Dispatchers.IO) {
                srv.accept().use { sock ->
                    sock.getInputStream().readBytes()
                    sock.getOutputStream().write("HTTP/1.1 200 OK\r\n\r\nok".toByteArray())
                    sock.getOutputStream().flush()
                }
            }
            val handler = EgressProxyHandler(
                policyClient = client,
                tracker = tracker,
                recordFailure = {},
                dnsResolve = { listOf(publicIp) },
                dial = { _, _, _ -> Socket(InetAddress.getLoopbackAddress(), srv.localPort) },
            )
            val run = tracker.beginRun(SandboxSlot.OFFLINE1, "curl http://fresh.example/")
            val response = withProxyPair(handler, SandboxSlot.OFFLINE1) { sock ->
                socks5Connect(sock, "fresh.example", 80)
                sock.getOutputStream().write("GET / HTTP/1.1\r\nHost: fresh.example\r\n\r\n".toByteArray())
                sock.getOutputStream().flush()
                sock.shutdownOutput()
                String(sock.getInputStream().readBytes(), Charsets.ISO_8859_1)
            }
            job.await()
            assertTrue(response.endsWith("ok"))
            assertEquals(1, client.askCount.get())
            run.finishAndReport()
            assertEquals("fresh.example", reports.single().reached.single().host)
        }
    }

    @Test
    fun udpAssociateAndBindAreRefusedWithCommandNotSupported() = runBlocking {
        val client = FakePolicyClient(
            policy = EgressPolicyReply.build(InternetAccess.ALLOWED_SITES, patterns("example.com"), emptyList(), "asgn-1", "Owner"),
        )
        val tracker = EgressTracker(client, {})
        val handler = EgressProxyHandler(policyClient = client, tracker = tracker, recordFailure = {})
        for (cmd in listOf(0x02, 0x03)) {
            val replyCode = withProxyPair(handler, SandboxSlot.OFFLINE1) { sock ->
                val out = sock.getOutputStream()
                val inp = sock.getInputStream()
                out.write(byteArrayOf(0x05, 0x01, 0x00))
                out.flush()
                assertEquals(2, Socks5Wire.readExact(inp, 2).size)
                out.write(byteArrayOf(0x05, cmd.toByte(), 0x00, 0x01, 1, 1, 1, 1, 0x00, 0x35))
                out.flush()
                Socks5Wire.readExact(inp, 10)[1].toInt() and 0xFF
            }
            assertEquals(Socks5Wire.REPLY_COMMAND_NOT_SUPPORTED, replyCode)
        }
    }

    @Test
    fun internetOffRefusesAndRecordsInternetOff() = runBlocking {
        val reports = CopyOnWriteArrayList<EgressReportPayload>()
        val client = FakePolicyClient(
            policy = EgressPolicyReply.build(InternetAccess.OFF, patterns("example.com"), emptyList(), "asgn-1", "Owner"),
            reports = reports,
        )
        val tracker = EgressTracker(client, {})
        val handler = EgressProxyHandler(policyClient = client, tracker = tracker, recordFailure = {})
        val run = tracker.beginRun(SandboxSlot.OFFLINE1, "curl https://example.com/")
        val code = withProxyPair(handler, SandboxSlot.OFFLINE1) { socks5ConnectCode(it, "example.com", 443) }
        assertEquals(Socks5Wire.REPLY_NOT_ALLOWED, code)
        val footers = run.finishAndReport()
        assertEquals(listOf("[receptor: blocked example.com: internet is off for this agent]"), footers)
        assertFalse(reports.isEmpty())
    }

    @Test
    fun closingAnAssignmentsOpenConnectionsStopsBytesOnThatStreamOnly() = runBlocking {
        val reports = CopyOnWriteArrayList<EgressReportPayload>()
        val client = object : EgressPolicyClient {
            override suspend fun fetchPolicy(slot: SandboxSlot, uid: Int) = EgressPolicyReply.build(
                InternetAccess.ALLOWED_SITES,
                patterns("example.com"),
                emptyList(),
                if (slot == SandboxSlot.OFFLINE1) "asgn-1" else "asgn-2",
                "Owner",
            )

            override suspend fun askSite(slot: SandboxSlot, uid: Int, host: String, port: Int, command: String?, callId: String?) =
                EgressAskOutcome.DECLINED

            override suspend fun report(payload: EgressReportPayload) {
                reports += payload
            }
        }
        val tracker = EgressTracker(client, {})
        val firstSent = CountDownLatch(1)
        val releaseSecond = CountDownLatch(1)
        val otherReady = CountDownLatch(1)
        ServerSocket(0, 2, InetAddress.getLoopbackAddress()).use { srv ->
            val handler = EgressProxyHandler(
                policyClient = client,
                tracker = tracker,
                recordFailure = {},
                dnsResolve = { listOf(publicIp) },
                dial = { _, _, _ -> Socket(InetAddress.getLoopbackAddress(), srv.localPort) },
            )
            val upstreamOne = async(Dispatchers.IO) {
                srv.accept().use { sock ->
                    val headers = ByteArray(128)
                    sock.getInputStream().read(headers)
                    sock.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 13\r\n\r\nfirst\n".toByteArray())
                    sock.getOutputStream().flush()
                    firstSent.countDown()
                    assertTrue(releaseSecond.await(5, TimeUnit.SECONDS))
                    runCatching {
                        sock.getOutputStream().write("second\n".toByteArray())
                        sock.getOutputStream().flush()
                    }
                }
            }
            val runOne = tracker.beginRun(SandboxSlot.OFFLINE1, "stream-one")
            val streamOne = async(Dispatchers.IO) {
                withProxyPair(handler, SandboxSlot.OFFLINE1) { sock ->
                    socks5Connect(sock, "example.com", 80)
                    sock.getOutputStream().write("GET /one HTTP/1.1\r\nHost: example.com\r\n\r\n".toByteArray())
                    sock.getOutputStream().flush()
                    val buf = StringBuilder()
                    val chunk = ByteArray(1024)
                    val inp = sock.getInputStream()
                    while (!buf.contains("first\n")) {
                        val read = inp.read(chunk)
                        if (read < 0) break
                        buf.append(String(chunk, 0, read, Charsets.ISO_8859_1))
                    }
                    assertTrue(otherReady.await(5, TimeUnit.SECONDS))
                    handler.close(SandboxSlot.OFFLINE1, "asgn-1")
                    releaseSecond.countDown()
                    while (true) {
                        val read = runCatching { inp.read(chunk) }.getOrDefault(-1)
                        if (read < 0) break
                        buf.append(String(chunk, 0, read, Charsets.ISO_8859_1))
                    }
                    buf.toString()
                }
            }
            assertTrue(firstSent.await(5, TimeUnit.SECONDS))
            val upstreamTwo = async(Dispatchers.IO) {
                srv.accept().use { sock ->
                    val headers = ByteArray(128)
                    sock.getInputStream().read(headers)
                    otherReady.countDown()
                    assertTrue(releaseSecond.await(5, TimeUnit.SECONDS))
                    sock.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 10\r\n\r\nstill-open".toByteArray())
                    sock.getOutputStream().flush()
                }
            }
            val streamTwo = async(Dispatchers.IO) {
                withProxyPair(handler, SandboxSlot.OFFLINE2) { sock ->
                    socks5Connect(sock, "example.com", 80)
                    sock.getOutputStream().write("GET /two HTTP/1.1\r\nHost: example.com\r\n\r\n".toByteArray())
                    sock.getOutputStream().flush()
                    sock.shutdownOutput()
                    String(sock.getInputStream().readBytes(), Charsets.ISO_8859_1)
                }
            }
            val oneBody = streamOne.await()
            val twoBody = streamTwo.await()
            upstreamOne.await()
            upstreamTwo.await()
            assertTrue(oneBody.contains("first\n"))
            assertFalse(oneBody.contains("second"))
            assertTrue(twoBody.endsWith("still-open"))
            runOne.finishAndReport()
            assertTrue(reports.any { it.assignment == "asgn-1" && it.reached.any { h -> h.host == "example.com" && h.down > 0 } })
        }
    }
}
