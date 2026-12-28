package receptor.server.egress

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.junit.Assert.assertEquals
import receptor.core.net.SitePattern
import receptor.core.net.SitePatternResult
import receptor.core.sandbox.SandboxSlot
import receptor.core.wire.EgressAskOutcome
import receptor.core.wire.EgressPolicyReply
import receptor.core.wire.EgressReportPayload
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

internal object EgressProxyFixture {
    val publicIp: InetAddress = InetAddress.getByAddress(byteArrayOf(93, 184.toByte(), 216.toByte(), 34))

    fun patterns(vararg raw: String): List<SitePattern> =
        raw.map { (SitePattern.parse(it) as SitePatternResult.Valid).pattern }

    suspend fun <T> withProxyPair(
        handler: EgressProxyHandler,
        slot: SandboxSlot,
        block: suspend (Socket) -> T,
    ): T = coroutineScope {
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { pairServer ->
            val serverJob = async(Dispatchers.IO) {
                val accepted = pairServer.accept()
                handler.handle(slot, 10288, SocketEgressClientConnection(accepted))
            }
            val result = Socket(InetAddress.getLoopbackAddress(), pairServer.localPort).use { clientSock ->
                clientSock.soTimeout = 5_000
                block(clientSock)
            }
            serverJob.await()
            result
        }
    }

    fun socks5Connect(sock: Socket, host: String, port: Int) {
        assertEquals(Socks5Wire.REPLY_SUCCEEDED, socks5ConnectCode(sock, host, port))
    }

    fun socks5ConnectCode(sock: Socket, host: String, port: Int): Int {
        val out: OutputStream = sock.getOutputStream()
        val inp: InputStream = sock.getInputStream()
        out.write(byteArrayOf(0x05, 0x01, 0x00))
        out.flush()
        val greet = Socks5Wire.readExact(inp, 2)
        assertEquals(0x05, greet[0].toInt() and 0xFF)
        assertEquals(0x00, greet[1].toInt() and 0xFF)
        val hostBytes = host.toByteArray(Charsets.US_ASCII)
        val req = ByteArrayOutputStream()
        req.write(byteArrayOf(0x05, 0x01, 0x00, 0x03, hostBytes.size.toByte()))
        req.write(hostBytes)
        req.write(byteArrayOf(((port ushr 8) and 0xFF).toByte(), (port and 0xFF).toByte()))
        out.write(req.toByteArray())
        out.flush()
        val rep = Socks5Wire.readExact(inp, 10)
        return rep[1].toInt() and 0xFF
    }

    fun buildClientHelloPayload(sni: String?): ByteArray {
        val body = ByteArrayOutputStream()
        body.write(byteArrayOf(0x03, 0x03))
        body.write(ByteArray(32))
        body.write(0x00)
        body.write(byteArrayOf(0x00, 0x02, 0x13, 0x01))
        body.write(byteArrayOf(0x01, 0x00))
        if (sni != null) {
            val hostBytes = sni.toByteArray(Charsets.US_ASCII)
            val sniListLen = 3 + hostBytes.size
            val extLen = 2 + sniListLen
            val allExtLen = 4 + extLen
            body.write(byteArrayOf((allExtLen ushr 8).toByte(), allExtLen.toByte()))
            body.write(byteArrayOf(0x00, 0x00, (extLen ushr 8).toByte(), extLen.toByte()))
            body.write(byteArrayOf((sniListLen ushr 8).toByte(), sniListLen.toByte()))
            body.write(0x00)
            body.write(byteArrayOf((hostBytes.size ushr 8).toByte(), hostBytes.size.toByte()))
            body.write(hostBytes)
        }
        val payload = body.toByteArray()
        val handshake = ByteArrayOutputStream()
        handshake.write(0x01)
        handshake.write(byteArrayOf((payload.size ushr 16).toByte(), (payload.size ushr 8).toByte(), payload.size.toByte()))
        handshake.write(payload)
        return handshake.toByteArray()
    }

    fun buildClientHelloRecord(sni: String?): ByteArray {
        val hs = buildClientHelloPayload(sni)
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x16, 0x03, 0x01, (hs.size ushr 8).toByte(), hs.size.toByte()))
        out.write(hs)
        return out.toByteArray()
    }

    fun buildSplitClientHello(sni: String): Pair<ByteArray, ByteArray> {
        val hs = buildClientHelloPayload(sni)
        val mid = hs.size / 2
        val part1 = ByteArrayOutputStream().apply {
            write(byteArrayOf(0x16, 0x03, 0x01, (mid ushr 8).toByte(), mid.toByte()))
            write(hs, 0, mid)
        }.toByteArray()
        val rest = hs.size - mid
        val part2 = ByteArrayOutputStream().apply {
            write(byteArrayOf(0x16, 0x03, 0x01, (rest ushr 8).toByte(), rest.toByte()))
            write(hs, mid, rest)
        }.toByteArray()
        return part1 to part2
    }

    class FakePolicyClient(
        private val policy: EgressPolicyReply,
        private val askOutcome: EgressAskOutcome = EgressAskOutcome.DECLINED,
        private val reports: CopyOnWriteArrayList<EgressReportPayload> = CopyOnWriteArrayList(),
        private val policyAfterAsk: EgressPolicyReply = policy,
    ) : EgressPolicyClient {
        val askCount = AtomicInteger(0)

        override suspend fun fetchPolicy(slot: SandboxSlot, uid: Int): EgressPolicyReply =
            if (askCount.get() == 0) policy else policyAfterAsk

        override suspend fun askSite(slot: SandboxSlot, uid: Int, host: String, port: Int, command: String?, callId: String?): EgressAskOutcome {
            askCount.incrementAndGet()
            return askOutcome
        }

        override suspend fun report(payload: EgressReportPayload) {
            reports += payload
        }
    }
}
