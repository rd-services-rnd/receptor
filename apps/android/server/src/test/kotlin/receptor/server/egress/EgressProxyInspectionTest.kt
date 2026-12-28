package receptor.server.egress

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import receptor.core.net.EgressBlockReason
import receptor.core.policy.InternetAccess
import receptor.core.sandbox.SandboxSlot
import receptor.core.wire.EgressPolicyReply
import receptor.core.wire.EgressReportPayload
import receptor.server.egress.EgressProxyFixture.FakePolicyClient
import receptor.server.egress.EgressProxyFixture.buildClientHelloRecord
import receptor.server.egress.EgressProxyFixture.buildSplitClientHello
import receptor.server.egress.EgressProxyFixture.patterns
import receptor.server.egress.EgressProxyFixture.publicIp
import receptor.server.egress.EgressProxyFixture.socks5Connect
import receptor.server.egress.EgressProxyFixture.socks5ConnectCode
import receptor.server.egress.EgressProxyFixture.withProxyPair
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class EgressProxyInspectionTest {
    @Test
    fun splitTlsClientHelloWithMatchingSniRelaysToUpstream() = runBlocking {
        val reports = CopyOnWriteArrayList<EgressReportPayload>()
        val client = FakePolicyClient(
            policy = EgressPolicyReply.build(InternetAccess.ALLOWED_SITES, patterns("*.wikipedia.org"), emptyList(), "asgn-1", "Owner"),
            reports = reports,
        )
        val tracker = EgressTracker(client, {})
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { srv ->
            val upstreamJob = async(Dispatchers.IO) {
                srv.accept().use { sock ->
                    val data = sock.getInputStream().readBytes()
                    sock.getOutputStream().write(byteArrayOf(0x16, 0x03, 0x03, 0x00, 0x02, 0x02, 0x00))
                    sock.getOutputStream().flush()
                    data.size
                }
            }
            val handler = EgressProxyHandler(
                policyClient = client,
                tracker = tracker,
                recordFailure = {},
                dnsResolve = { listOf(publicIp) },
                dial = { _, _, _ -> Socket(InetAddress.getLoopbackAddress(), srv.localPort) },
            )
            val run = tracker.beginRun(SandboxSlot.OFFLINE1, "curl https://en.wikipedia.org/")
            val splitRecords = buildSplitClientHello("en.wikipedia.org")
            val reply = withProxyPair(handler, SandboxSlot.OFFLINE1) { sock ->
                assertEquals(Socks5Wire.REPLY_SUCCEEDED, socks5ConnectCode(sock, "en.wikipedia.org", 443))
                sock.getOutputStream().write(splitRecords.first)
                sock.getOutputStream().flush()
                sock.getOutputStream().write(splitRecords.second)
                sock.getOutputStream().flush()
                sock.shutdownOutput()
                sock.getInputStream().readBytes()
            }
            assertEquals(7, reply.size)
            assertEquals(splitRecords.first.size + splitRecords.second.size, upstreamJob.await())
            run.finishAndReport()
            assertEquals("en.wikipedia.org", reports.single().reached.single().host)
        }
    }

    @Test
    fun sniMismatchAndMissingSniDropBeforeDialingUpstream() = runBlocking {
        val reports = CopyOnWriteArrayList<EgressReportPayload>()
        val dialCount = AtomicInteger(0)
        val client = FakePolicyClient(
            policy = EgressPolicyReply.build(InternetAccess.ALLOWED_SITES, patterns("example.com"), emptyList(), "asgn-1", "Owner"),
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
        val run = tracker.beginRun(SandboxSlot.OFFLINE1, "curl --connect-to ...")
        withProxyPair(handler, SandboxSlot.OFFLINE1) { sock ->
            socks5Connect(sock, "example.com", 443)
            sock.getOutputStream().write(buildClientHelloRecord("evil.example"))
            sock.getOutputStream().flush()
            assertEquals(-1, sock.getInputStream().read())
        }
        withProxyPair(handler, SandboxSlot.OFFLINE1) { sock ->
            socks5Connect(sock, "example.com", 443)
            sock.getOutputStream().write(buildClientHelloRecord(null))
            sock.getOutputStream().flush()
            assertEquals(-1, sock.getInputStream().read())
        }
        assertEquals(0, dialCount.get())
        val footers = run.finishAndReport()
        assertEquals(listOf("[receptor: blocked example.com: name didn't match the connection (2 tries)]"), footers)
        assertEquals(EgressBlockReason.SNI_MISMATCH.key, reports.single().blocked.single().reason)
        assertEquals(2, reports.single().blocked.single().tries)
    }

    @Test
    fun httpHostMismatchAndDuplicateHostDropBeforeDialing() = runBlocking {
        val reports = CopyOnWriteArrayList<EgressReportPayload>()
        val dialCount = AtomicInteger(0)
        val client = FakePolicyClient(
            policy = EgressPolicyReply.build(InternetAccess.ALLOWED_SITES, patterns("example.com"), emptyList(), "asgn-1", "Owner"),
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
        val run = tracker.beginRun(SandboxSlot.OFFLINE1, "curl -H Host:evil.example http://example.com/")
        withProxyPair(handler, SandboxSlot.OFFLINE1) { sock ->
            socks5Connect(sock, "example.com", 80)
            sock.getOutputStream().write("GET / HTTP/1.1\r\nHost: evil.example\r\n\r\n".toByteArray())
            sock.getOutputStream().flush()
            assertEquals(-1, sock.getInputStream().read())
        }
        withProxyPair(handler, SandboxSlot.OFFLINE1) { sock ->
            socks5Connect(sock, "example.com", 80)
            sock.getOutputStream().write("GET / HTTP/1.1\r\nHost: example.com\r\nHost: evil.example\r\n\r\n".toByteArray())
            sock.getOutputStream().flush()
            assertEquals(-1, sock.getInputStream().read())
        }
        assertEquals(0, dialCount.get())
        val footers = run.finishAndReport()
        assertTrue(footers.single().contains("name didn't match the connection (2 tries)"))
        assertEquals(EgressBlockReason.HOST_MISMATCH.key, reports.single().blocked.single().reason)
    }

    @Test
    fun `traffic with no name to check is refused on web ports before dialing`() = runBlocking {
        val otherHost = "Host: other.example\r\n\r\n"
        val cases = listOf(
            80 to "\r\nPOST / HTTP/1.1\r\n$otherHost", 80 to "PROPFIND / HTTP/1.1\r\n$otherHost",
            80 to "PRI * HTTP/2.0\r\n\r\nSM\r\n\r\n", 80 to "SSH-2.0-client\r\n", 443 to "SSH-2.0-client\r\n", 443 to "\u0000\u0001\u0002",
        )
        for ((port, start) in cases) {
            val dialCount = AtomicInteger(0)
            val policy = FakePolicyClient(EgressPolicyReply.build(InternetAccess.ALLOWED_SITES, patterns("example.com"), emptyList(), "asgn-1", "Owner"))
            val handler = EgressProxyHandler(policy, EgressTracker(policy, {}), {}, { listOf(publicIp) }, { _, _, _ -> dialCount.incrementAndGet(); error("must not dial") })
            withProxyPair(handler, SandboxSlot.OFFLINE1) { sock ->
                socks5Connect(sock, "example.com", port)
                sock.getOutputStream().write(start.toByteArray())
                sock.getOutputStream().flush()
                assertEquals(-1, sock.getInputStream().read())
            }
            assertEquals("$port $start", 0, dialCount.get())
        }
    }

    @Test
    fun `another protocol still reaches a port the owner named`() = runBlocking {
        val policy = FakePolicyClient(EgressPolicyReply.build(InternetAccess.ALLOWED_SITES, patterns("example.com:2222"), emptyList(), "asgn-1", "Owner"))
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { upstream ->
            val received = async(Dispatchers.IO) { upstream.accept().use { it.getInputStream().readBytes().decodeToString() } }
            val handler = EgressProxyHandler(policy, EgressTracker(policy, {}), {}, { listOf(publicIp) }, { _, _, _ -> Socket(InetAddress.getLoopbackAddress(), upstream.localPort) })
            withProxyPair(handler, SandboxSlot.OFFLINE1) { sock ->
                socks5Connect(sock, "example.com", 2222)
                sock.getOutputStream().write("SSH-2.0-client\r\n".toByteArray())
                sock.shutdownOutput()
                sock.getInputStream().readBytes()
            }
            assertEquals("SSH-2.0-client\r\n", received.await())
        }
    }

    @Test
    fun `each request on a plain HTTP connection must use the selected host`() = runBlocking {
        val policy = FakePolicyClient(
            policy = EgressPolicyReply.build(InternetAccess.ALLOWED_SITES, patterns("example.test"), emptyList(), "assignment", "Owner"),
        )
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { upstream ->
            val received = async(Dispatchers.IO) { upstream.accept().use { it.getInputStream().readBytes().decodeToString() } }
            val handler = EgressProxyHandler(
                policyClient = policy,
                tracker = EgressTracker(policy, {}),
                recordFailure = {},
                dnsResolve = { listOf(publicIp) },
                dial = { _, _, _ -> Socket(InetAddress.getLoopbackAddress(), upstream.localPort) },
            )
            val first = "POST /one HTTP/1.1\r\nHost: example.test\r\nContent-Length: 4\r\n\r\nbody"
            val second = "POST /two HTTP/1.1\r\nHost: example.test\r\nTransfer-Encoding: chunked\r\n\r\n" +
                "4\r\nbody\r\n0\r\nTrace-Id: test\r\n\r\n"
            val wrongHost = "GET /three HTTP/1.1\r\nHost: another.example.test\r\n\r\n"
            withProxyPair(handler, SandboxSlot.OFFLINE1) { sock ->
                socks5Connect(sock, "example.test", 80)
                sock.getOutputStream().write((first + second + wrongHost).encodeToByteArray())
                sock.shutdownOutput()
                sock.getInputStream().readBytes()
            }
            assertEquals(first + second, received.await())
        }
    }

    @Test
    fun dnsRebindingToLoopbackLanTailnetOrLinkLocalIsRefusedBeforeDialing() = runBlocking {
        val badIps = listOf(
            InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)),
            InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 1, 5)),
            InetAddress.getByAddress(byteArrayOf(100, 64, 0, 1)),
            InetAddress.getByAddress(byteArrayOf(169.toByte(), 254.toByte(), 1, 1)),
        )
        for (badIp in badIps) {
            val reports = CopyOnWriteArrayList<EgressReportPayload>()
            val dialCount = AtomicInteger(0)
            val client = FakePolicyClient(
                policy = EgressPolicyReply.build(InternetAccess.ALLOWED_SITES, patterns("example.com"), emptyList(), "asgn-1", "Owner"),
                reports = reports,
            )
            val tracker = EgressTracker(client, {})
            val handler = EgressProxyHandler(
                policyClient = client,
                tracker = tracker,
                recordFailure = {},
                dnsResolve = { listOf(badIp) },
                dial = { _, _, _ -> dialCount.incrementAndGet(); error("must not dial") },
            )
            val run = tracker.beginRun(SandboxSlot.OFFLINE1, "curl https://example.com/")
            val code = withProxyPair(handler, SandboxSlot.OFFLINE1) { socks5ConnectCode(it, "example.com", 443) }
            assertEquals(Socks5Wire.REPLY_NOT_ALLOWED, code)
            assertEquals(0, dialCount.get())
            run.finishAndReport()
            assertEquals(EgressBlockReason.DISALLOWED_ADDRESS.key, reports.single().blocked.single().reason)
        }
    }

    @Test
    fun explicitTailnetEntryReachesPrivateAddress() = runBlocking {
        val tailnetIp = InetAddress.getByAddress(byteArrayOf(100, 64, 1, 2))
        val client = FakePolicyClient(
            policy = EgressPolicyReply.build(InternetAccess.ALLOWED_SITES, patterns("box.my.ts.net:8080"), emptyList(), "asgn-1", "Owner"),
        )
        val tracker = EgressTracker(client, {})
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { srv ->
            val job = async(Dispatchers.IO) {
                srv.accept().use { sock ->
                    sock.getInputStream().readBytes()
                    sock.getOutputStream().write("HTTP/1.1 200 OK\r\n\r\nts".toByteArray())
                    sock.getOutputStream().flush()
                }
            }
            val handler = EgressProxyHandler(
                policyClient = client,
                tracker = tracker,
                recordFailure = {},
                dnsResolve = { listOf(tailnetIp) },
                dial = { _, _, _ -> Socket(InetAddress.getLoopbackAddress(), srv.localPort) },
            )
            val response = withProxyPair(handler, SandboxSlot.OFFLINE1) { sock ->
                socks5Connect(sock, "box.my.ts.net", 8080)
                sock.getOutputStream().write("GET / HTTP/1.1\r\nHost: box.my.ts.net:8080\r\n\r\n".toByteArray())
                sock.getOutputStream().flush()
                sock.shutdownOutput()
                String(sock.getInputStream().readBytes(), Charsets.ISO_8859_1)
            }
            job.await()
            assertTrue(response.endsWith("ts"))
        }
    }
}
