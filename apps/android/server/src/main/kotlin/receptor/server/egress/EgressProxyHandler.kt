package receptor.server.egress

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import receptor.core.net.EgressBlockReason
import receptor.core.net.EgressDecision
import receptor.core.net.EgressVerdict
import receptor.core.net.HttpHostHeader
import receptor.core.net.HttpInspection
import receptor.core.net.SitePattern
import receptor.core.net.TlsClientHello
import receptor.core.net.TlsInspection
import receptor.core.sandbox.SandboxEgress
import receptor.core.sandbox.SandboxSlot
import receptor.core.wire.EgressAskOutcome
import receptor.core.wire.EgressPolicyReply
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicLong

interface EgressClientConnection : Closeable {
    val input: InputStream
    val output: OutputStream

    fun shutdownOutput()

    fun setSoTimeout(timeoutMs: Int)

    fun abort() = close()
}

class SocketEgressClientConnection(
    private val socket: Socket,
    private val recordFailure: (String) -> Unit = {},
) : EgressClientConnection {
    override val input: InputStream get() = socket.getInputStream()
    override val output: OutputStream get() = socket.getOutputStream()

    override fun shutdownOutput() {
        runCatching { socket.shutdownOutput() }.onFailure { recordFailure("Egress client output shutdown failed") }
    }

    override fun setSoTimeout(timeoutMs: Int) {
        socket.soTimeout = timeoutMs
    }

    override fun close() {
        socket.close()
    }
}

class EgressProxyHandler(
    private val policyClient: EgressPolicyClient,
    private val tracker: EgressTracker,
    private val recordFailure: (String) -> Unit,
    private val dnsResolve: (String) -> List<InetAddress> = { InetAddress.getAllByName(it).toList() },
    private val dial: (InetAddress, Int, Int) -> Socket = ::dialTcp,
    private val connectTimeoutMs: Int = DEFAULT_CONNECT_TIMEOUT_MS,
    private val handshakeTimeoutMs: Int = DEFAULT_HANDSHAKE_TIMEOUT_MS,
    private val idleTimeoutMs: Int = DEFAULT_IDLE_TIMEOUT_MS,
    private val policyCheckIntervalMs: Long = DEFAULT_POLICY_CHECK_INTERVAL_MS,
) {
    private val activeConnections = ActiveEgressConnections(recordFailure)
    private val siteAsks = PendingSiteAsks()
    private val threadsBySlot = SandboxSlot.entries.associateWith { Dispatchers.IO.limitedParallelism(THREADS_PER_SLOT) }

    fun close(slot: SandboxSlot, assignment: String) = activeConnections.close(slot, assignment)

    fun revoke() = activeConnections.revoke()

    fun closeAll() = activeConnections.closeAll()

    suspend fun handle(slot: SandboxSlot, uid: Int, client: EgressClientConnection) {
        withContext(threadsBySlot.getValue(slot)) {
            client.use { conn ->
                val active = activeConnections.register(slot, conn)
                try {
                    if (!active.isClosed) serve(slot, uid, conn, active)
                } catch (e: CancellationException) {
                    if (!active.isClosed) throw e
                } catch (e: IOException) {
                    recordFailure("Egress proxy connection closed")
                } catch (e: Exception) {
                    recordFailure("Egress proxy connection failed")
                } finally {
                    activeConnections.unregister(active)
                }
            }
        }
    }

    private suspend fun serve(slot: SandboxSlot, uid: Int, client: EgressClientConnection, active: ActiveEgressConnections.Entry) {
        client.setSoTimeout(handshakeTimeoutMs)
        if (!Socks5Wire.negotiateNoAuth(client.input, client.output)) return
        val request = when (val parsed = Socks5Wire.readRequest(client.input)) {
            is Socks5Request.Connect -> parsed
            is Socks5Request.Refuse -> {
                Socks5Wire.writeReply(client.output, parsed.replyCode)
                return
            }
            Socks5Request.Malformed -> return
        }

        val policy = fetchPolicyOrClosed(slot, uid)
        if (!active.bindAssignment(policy.assignment)) return
        val verdict = policy.toDecision(request)
        val matched = when (verdict) {
            is EgressVerdict.Allowed -> verdict.matched
            is EgressVerdict.Blocked -> {
                tracker.recordBlocked(slot, policy.assignment, request.host, request.port, verdict.reason, policy.owner)
                Socks5Wire.writeReply(client.output, Socks5Wire.REPLY_NOT_ALLOWED)
                return
            }
            is EgressVerdict.Ask -> {
                val outcome = askSiteWhileOpen(slot, uid, verdict, active) ?: return
                if (outcome != EgressAskOutcome.ALLOWED) {
                    val reason = outcome.toBlockReason() ?: EgressBlockReason.NOT_ALLOWED
                    tracker.recordBlocked(slot, policy.assignment, verdict.host, verdict.port, reason, policy.owner)
                    Socks5Wire.writeReply(client.output, Socks5Wire.REPLY_NOT_ALLOWED)
                    return
                }
                val updatedPolicy = fetchPolicyOrClosed(slot, uid)
                if (active.isClosed) return
                val updatedVerdict = updatedPolicy.toDecision(request)
                if (policy.assignment == null || updatedPolicy.assignment != policy.assignment || updatedVerdict !is EgressVerdict.Allowed) {
                    val reason = (updatedVerdict as? EgressVerdict.Blocked)?.reason ?: EgressBlockReason.NOT_ALLOWED
                    tracker.recordBlocked(slot, policy.assignment, verdict.host, verdict.port, reason, policy.owner)
                    Socks5Wire.writeReply(client.output, Socks5Wire.REPLY_NOT_ALLOWED)
                    return
                }
                updatedVerdict.matched
            }
        }

        val canonicalHost = SitePattern.normalizeHost(request.host) ?: run {
            tracker.recordBlocked(slot, policy.assignment, request.host, request.port, EgressBlockReason.INVALID_TARGET, policy.owner)
            Socks5Wire.writeReply(client.output, Socks5Wire.REPLY_NOT_ALLOWED)
            return
        }

        val addresses = resolveAddressesOrNull(canonicalHost)
        if (active.isClosed) return
        if (addresses == null || addresses.isEmpty()) {
            Socks5Wire.writeReply(client.output, Socks5Wire.REPLY_HOST_UNREACHABLE)
            return
        }
        if (addresses.any { !EgressDecision.isAllowedAddress(matched, it.address) }) {
            tracker.recordBlocked(slot, policy.assignment, canonicalHost, request.port, EgressBlockReason.DISALLOWED_ADDRESS, policy.owner)
            Socks5Wire.writeReply(client.output, Socks5Wire.REPLY_NOT_ALLOWED)
            return
        }

        Socks5Wire.writeReply(client.output, Socks5Wire.REPLY_SUCCEEDED)
        val inspection = readAndInspectInitialBytes(client.input, canonicalHost, request.port)
        if (active.isClosed) return
        when (inspection) {
            InitialInspection.Closed -> return
            is InitialInspection.Blocked -> {
                tracker.recordBlocked(slot, policy.assignment, canonicalHost, request.port, inspection.reason, policy.owner)
                return
            }
            is InitialInspection.Forward, is InitialInspection.Http -> Unit
        }

        val upstream = dialFirstOrNull(addresses, request.port) ?: return
        if (!active.attachUpstream(upstream)) return
        val upBytes = AtomicLong(0L)
        val downBytes = AtomicLong(0L)
        try {
            upstream.soTimeout = idleTimeoutMs
            client.setSoTimeout(idleTimeoutMs)
            val httpUpload = when (inspection) {
                is InitialInspection.Forward -> {
                    writeTransfer(upstream.getOutputStream(), inspection.bytes, inspection.bytes.size, upBytes)
                    null
                }
                is InitialInspection.Http -> HttpEgressUpload(client.input, inspection.bytes, canonicalHost, request.port)
                else -> error("Initial egress inspection did not allow this connection")
            }
            coroutineScope {
                val siteWatch = launch { closeWhenNoLongerAllowed(slot, uid, request, policy, active) }
                relay(threadsBySlot.getValue(slot), client, upstream, upBytes, downBytes, httpUpload) {
                    tracker.recordBlocked(slot, policy.assignment, canonicalHost, request.port, EgressBlockReason.HOST_MISMATCH, policy.owner)
                }
                siteWatch.cancel()
            }
        } finally {
            runCatching { upstream.close() }.onFailure { recordFailure("Egress upstream close failed") }
            tracker.recordReached(slot, policy.assignment, canonicalHost, upBytes.get(), downBytes.get())
        }
    }

    private suspend fun closeWhenNoLongerAllowed(
        slot: SandboxSlot,
        uid: Int,
        request: Socks5Request.Connect,
        opened: EgressPolicyReply,
        active: ActiveEgressConnections.Entry,
    ) {
        var current = fetchPolicyOrClosed(slot, uid)
        while (current.assignment == opened.assignment && current.toDecision(request) is EgressVerdict.Allowed) {
            delay(policyCheckIntervalMs)
            current = fetchPolicyOrClosed(slot, uid)
        }
        active.closeNow()
        val reason = findSiteListReason(current.toDecision(request))
        if (current.assignment != opened.assignment || reason == null) return
        withContext(NonCancellable) {
            tracker.recordBlocked(slot, opened.assignment, request.host, request.port, reason, opened.owner)
        }
    }

    private fun findSiteListReason(verdict: EgressVerdict): EgressBlockReason? = when (verdict) {
        is EgressVerdict.Ask -> EgressBlockReason.NOT_ALLOWED
        is EgressVerdict.Blocked -> verdict.reason.takeIf { it == EgressBlockReason.ON_BLOCKED_LIST }
        is EgressVerdict.Allowed -> null
    }

    private fun EgressPolicyReply.toDecision(request: Socks5Request.Connect): EgressVerdict = EgressDecision.decide(
        access = toAccess(),
        allowedSites = toAllowedPatterns(),
        blockedSites = toBlockedPatterns(),
        host = request.host,
        port = request.port,
    )

    private suspend fun fetchPolicyOrClosed(slot: SandboxSlot, uid: Int): EgressPolicyReply = try {
        policyClient.fetchPolicy(slot, uid)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        recordFailure("Egress policy lookup failed")
        EgressPolicyReply.CLOSED
    }

    private suspend fun askSiteWhileOpen(
        slot: SandboxSlot,
        uid: Int,
        site: EgressVerdict.Ask,
        active: ActiveEgressConnections.Entry,
    ): EgressAskOutcome? = coroutineScope {
        val ask = async { siteAsks.askOncePerSite(slot, site.suggested) { askSiteOrUnavailable(slot, uid, site.host, site.port) } }
        if (!active.setPendingAsk(ask)) return@coroutineScope null
        try {
            ask.await().takeUnless { active.isClosed }
        } catch (e: CancellationException) {
            if (active.isClosed) null else throw e
        } finally {
            active.setPendingAsk(null)
        }
    }

    private suspend fun askSiteOrUnavailable(slot: SandboxSlot, uid: Int, host: String, port: Int): EgressAskOutcome = try {
        val active = tracker.currentCall(slot)
        policyClient.askSite(slot, uid, host, port, active?.command, active?.callId)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        recordFailure("Egress site request failed")
        EgressAskOutcome.UNAVAILABLE
    }

    private fun resolveAddressesOrNull(host: String): List<InetAddress>? = try {
        dnsResolve(host)
    } catch (e: Exception) {
        recordFailure("Egress name lookup failed")
        null
    }

    private fun readAndInspectInitialBytes(input: InputStream, host: String, port: Int): InitialInspection {
        val collected = ByteArrayOutputStream()
        val chunk = ByteArray(SNIFF_CHUNK_BYTES)
        while (collected.size() < MAX_SNIFF_BYTES) {
            val remaining = MAX_SNIFF_BYTES - collected.size()
            val read = try {
                input.read(chunk, 0, minOf(chunk.size, remaining))
            } catch (e: IOException) {
                recordFailure("Egress initial read failed")
                return InitialInspection.Closed
            }
            if (read < 0) return InitialInspection.Closed
            if (read == 0) continue
            collected.write(chunk, 0, read)
            val bytes = collected.toByteArray()
            when (val tls = TlsClientHello.inspect(bytes, bytes.size)) {
                TlsInspection.NeedMore -> continue
                TlsInspection.Malformed -> return InitialInspection.Blocked(EgressBlockReason.SNI_MISMATCH)
                is TlsInspection.Parsed -> {
                    val failure = EgressDecision.checkTlsName(host, tls)
                    return if (failure != null) InitialInspection.Blocked(failure) else InitialInspection.Forward(bytes)
                }
                TlsInspection.NotTls -> when (val http = HttpHostHeader.inspect(bytes, bytes.size)) {
                    HttpInspection.NeedMore -> continue
                    HttpInspection.Malformed -> return InitialInspection.Blocked(EgressBlockReason.HOST_MISMATCH)
                    is HttpInspection.Parsed -> {
                        val failure = EgressDecision.checkHttpHost(host, port, http.hostHeader)
                        return if (failure != null) InitialInspection.Blocked(failure) else InitialInspection.Http(bytes)
                    }
                    HttpInspection.NotHttp -> {
                        val failure = EgressDecision.checkUnnamedProtocol(port)
                        return if (failure != null) InitialInspection.Blocked(failure) else InitialInspection.Forward(bytes)
                    }
                }
            }
        }
        return InitialInspection.Blocked(EgressBlockReason.SNI_MISMATCH)
    }

    private fun dialFirstOrNull(addresses: List<InetAddress>, port: Int): Socket? {
        for (address in addresses) {
            try {
                return dial(address, port, connectTimeoutMs)
            } catch (e: IOException) {
                recordFailure("Egress upstream dial failed")
            }
        }
        return null
    }

    private suspend fun relay(
        threads: CoroutineDispatcher,
        client: EgressClientConnection,
        upstream: Socket,
        upBytes: AtomicLong,
        downBytes: AtomicLong,
        httpUpload: HttpEgressUpload?,
        reportHttpRefusal: suspend () -> Unit,
    ) = coroutineScope {
        val upload = async(threads) {
            val sink = upstream.getOutputStream()
            if (httpUpload == null) {
                copyHalf(client.input, sink, upBytes) { shutdownUpstreamOutput(upstream) }
            } else {
                try {
                    if (!httpUpload.copyRequests { bytes, size -> writeTransfer(sink, bytes, size, upBytes) }) reportHttpRefusal()
                } catch (e: IOException) {
                    recordFailure("Egress HTTP upload ended")
                } finally {
                    shutdownUpstreamOutput(upstream)
                }
            }
        }
        val download = async(threads) {
            copyHalf(upstream.getInputStream(), client.output, downBytes) {
                client.shutdownOutput()
            }
        }
        try {
            upload.await()
            download.await()
        } finally {
            coroutineContext.cancelChildren()
        }
    }

    private fun copyHalf(
        source: InputStream,
        sink: OutputStream,
        counter: AtomicLong,
        onEof: () -> Unit,
    ) {
        val buffer = ByteArray(RELAY_BUFFER_BYTES)
        try {
            while (true) {
                val read = source.read(buffer)
                if (read < 0) {
                    onEof()
                    return
                }
                if (read == 0) continue
                writeTransfer(sink, buffer, read, counter)
            }
        } catch (e: IOException) {
            recordFailure("Egress relay copy ended")
        }
    }

    private fun writeTransfer(sink: OutputStream, bytes: ByteArray, sizeBytes: Int, counter: AtomicLong) {
        sink.write(bytes, 0, sizeBytes)
        sink.flush()
        counter.addAndGet(sizeBytes.toLong())
    }

    private fun shutdownUpstreamOutput(upstream: Socket) {
        runCatching { upstream.shutdownOutput() }.onFailure { recordFailure("Egress upstream output shutdown failed") }
    }

    private sealed interface InitialInspection {
        data object Closed : InitialInspection

        data class Blocked(val reason: EgressBlockReason) : InitialInspection

        data class Forward(val bytes: ByteArray) : InitialInspection

        data class Http(val bytes: ByteArray) : InitialInspection
    }

    companion object {
        const val DEFAULT_CONNECT_TIMEOUT_MS = 15_000
        const val DEFAULT_HANDSHAKE_TIMEOUT_MS = 10_000
        const val DEFAULT_IDLE_TIMEOUT_MS = 120_000
        const val DEFAULT_POLICY_CHECK_INTERVAL_MS = 5_000L
        private const val THREADS_PER_SLOT = 2 * SandboxEgress.MAX_CONNECTIONS_PER_SLOT
        private const val SNIFF_CHUNK_BYTES = 4 * 1024
        private const val RELAY_BUFFER_BYTES = 16 * 1024
        private val MAX_SNIFF_BYTES = maxOf(TlsClientHello.MAX_INSPECT_BYTES, HttpHostHeader.MAX_HEADER_BYTES)

        private fun dialTcp(address: InetAddress, port: Int, timeoutMs: Int): Socket {
            val socket = Socket()
            try {
                socket.connect(InetSocketAddress(address, port), timeoutMs)
                return socket
            } catch (e: Exception) {
                socket.close()
                throw e
            }
        }
    }
}
