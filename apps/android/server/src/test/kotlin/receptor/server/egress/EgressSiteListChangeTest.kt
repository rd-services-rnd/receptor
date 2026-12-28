package receptor.server.egress

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import receptor.core.net.EgressBlockReason
import receptor.core.policy.InternetAccess
import receptor.core.sandbox.SandboxSlot
import receptor.core.wire.EgressAskOutcome
import receptor.core.wire.EgressPolicyReply
import receptor.core.wire.EgressReportPayload
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList

class EgressSiteListChangeTest {
    private val siteAllowed = policy(allowed = listOf("site.example"))
    private val reports = CopyOnWriteArrayList<EgressReportPayload>()

    @Volatile private var current = siteAllowed

    @Test fun blockingASiteClosesItsOpenConnectionAndRecordsWhy() {
        assertEquals(EgressBlockReason.ON_BLOCKED_LIST.key, findReasonAfterClose(policy(listOf("site.example"), blocked = listOf("site.example"))))
    }

    @Test fun removingASiteFromAllowedSitesClosesItsOpenConnectionAndRecordsWhy() {
        assertEquals(EgressBlockReason.NOT_ALLOWED.key, findReasonAfterClose(policy(allowed = emptyList())))
    }

    @Test fun aConnectionClosedBecauseThePhoneIsPausedIsNotRecordedAsBlocked() {
        assertEquals(null, findReasonAfterClose(EgressPolicyReply.CLOSED))
    }

    @Test fun changingAnotherSiteLeavesTheConnectionOpen() = withOpenConnection { client, upstream ->
        current = policy(allowed = listOf("site.example"), blocked = listOf("other.example"))
        Thread.sleep(CHECK_INTERVAL_MS * 5)
        upstream.getOutputStream().write(byteArrayOf(7, 8))
        assertArrayEquals(byteArrayOf(7, 8), Socks5Wire.readExact(client.getInputStream(), 2))
    }

    private fun findReasonAfterClose(changed: EgressPolicyReply): String? {
        withOpenConnection { client, upstream ->
            current = changed
            assertEquals(-1, client.getInputStream().read())
            assertEquals(-1, upstream.getInputStream().read())
        }
        return reports.flatMap { it.blocked }.singleOrNull()?.reason
    }

    private fun withOpenConnection(block: (Socket, Socket) -> Unit) = runBlocking<Unit> {
        val tracker = EgressTracker(client, {})
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            val handler = EgressProxyHandler(
                policyClient = client,
                tracker = tracker,
                recordFailure = {},
                dnsResolve = { listOf(EgressProxyFixture.publicIp) },
                dial = { _, _, _ -> Socket(InetAddress.getLoopbackAddress(), server.localPort) },
                policyCheckIntervalMs = CHECK_INTERVAL_MS,
            )
            val run = tracker.beginRun(SandboxSlot.OFFLINE1, "sync")
            EgressProxyFixture.withProxyPair(handler, SandboxSlot.OFFLINE1) { socket ->
                EgressProxyFixture.socks5Connect(socket, "site.example", 443)
                val hello = EgressProxyFixture.buildClientHelloRecord("site.example")
                socket.getOutputStream().write(hello)
                server.accept().use { upstream ->
                    upstream.soTimeout = 5_000
                    assertArrayEquals(hello, Socks5Wire.readExact(upstream.getInputStream(), hello.size))
                    block(socket, upstream)
                }
            }
            run.finishAndReport()
        }
    }

    private val client = object : EgressPolicyClient {
        override suspend fun fetchPolicy(slot: SandboxSlot, uid: Int) = current

        override suspend fun askSite(slot: SandboxSlot, uid: Int, host: String, port: Int, command: String?, callId: String?) =
            EgressAskOutcome.DECLINED

        override suspend fun report(payload: EgressReportPayload) {
            reports += payload
        }
    }

    private fun policy(allowed: List<String>, blocked: List<String> = emptyList()) =
        EgressPolicyReply(InternetAccess.ALLOWED_SITES.key, allowed, blocked, "assignment-1", "Owner")

    private companion object {
        const val CHECK_INTERVAL_MS = 20L
    }
}
