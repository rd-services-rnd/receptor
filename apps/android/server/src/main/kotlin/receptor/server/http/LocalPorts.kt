package receptor.server.http

import io.ktor.server.application.serverConfig
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.connector
import io.ktor.server.engine.embeddedServer
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import receptor.core.FailureRecorder
import receptor.core.catchAndRecordFailure
import receptor.core.connection.ListenPort
import receptor.core.connection.PortNumber
import receptor.core.connection.PublicOrigin
import receptor.server.direct.PublicListener
import java.net.BindException
import java.net.InetAddress
import java.net.NetworkInterface

class LocalPorts(
    private val recordFailure: FailureRecorder,
    private val port: Int = LocalHttpServer.DEFAULT_PORT,
    private val publicPort: Int = PublicListener.PORT,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val calls = ActiveCalls()
    private val servers = LinkedHashMap<String, EmbeddedServer<*, *>>()
    private var publicListener: PublicListener? = null
    private val taken = LinkedHashSet<ListenPort>()
    private var tailnet: String? = null

    @Volatile private var http: HttpConfig? = null

    @Synchronized
    fun answerWith(config: HttpConfig?) {
        http = config
        if (config == null) runBlocking { calls.end(END_GRACE_MS) }
    }

    @Synchronized
    fun bind(tailnetAddress: String?) {
        val wanted = listOfNotNull(LocalHttpServer.LOOPBACK to ListenPort.THIS_PHONE, tailnetAddress?.let { it to ListenPort.TAILNET })
        for ((address, listenPort) in wanted) if (address !in servers) holdOrMarkTaken(listenPort, address) { servers[address] = startServer(address) }
        for (address in servers.keys - wanted.map { it.first }.toSet()) servers.remove(address)?.stop(STOP_GRACE_MS, STOP_TIMEOUT_MS)
        if (tailnetAddress == null) taken -= ListenPort.TAILNET
        tailnet = tailnetAddress
        publicListener?.let { bindPublicListener(it) }
    }

    @Synchronized
    fun bindPublic(origin: PublicOrigin?) {
        if (publicListener?.origin != origin) {
            publicListener?.close()
            taken -= ListenPort.WEB_ADDRESS
            publicListener = origin?.let { PublicListener({ http }, it, scope, recordFailure, calls) }
        }
        publicListener?.let { bindPublicListener(it) }
    }

    @Synchronized
    fun listTaken(): Set<ListenPort> = taken.toSet()

    @Synchronized
    fun listHeldAddresses(): List<String> = servers.keys.toList()

    @Synchronized
    fun findBoundPort(): Int? = servers.values.firstOrNull()?.let { runBlocking { it.engine.resolvedConnectors().first().port } }

    @Synchronized
    fun close() {
        answerWith(null)
        bindPublic(null)
        servers.values.forEach { it.stop(STOP_GRACE_MS, STOP_TIMEOUT_MS) }
        servers.clear()
        taken.clear()
        tailnet = null
    }

    private fun startServer(address: String): EmbeddedServer<*, *> {
        val config = serverConfig {
            parentCoroutineContext = bindFailuresAreThrownByStart
            module { receptorModule(calls) { http } }
        }
        val server = embeddedServer(CIO, config) {
            connector {
                host = address
                port = this@LocalPorts.port
            }
        }
        try {
            return server.start(wait = false)
        } catch (e: Exception) {
            server.stop(0, 0)
            throw findBindFailure(e) ?: e
        }
    }

    private val bindFailuresAreThrownByStart = CoroutineExceptionHandler { _, e ->
        if (findBindFailure(e) == null) recordFailure("Local server task failed")
    }

    private fun findBindFailure(failure: Throwable): BindException? =
        generateSequence(failure) { it.cause }.filterIsInstance<BindException>().firstOrNull()

    private fun holdOrMarkTaken(listenPort: ListenPort, address: String, hold: () -> Unit) {
        try {
            hold()
            taken -= listenPort
        } catch (e: BindException) {
            if (!isAddressOfThisPhone(address)) throw e
            val isNew = taken.none { it.number == listenPort.number }
            taken += listenPort
            if (isNew) recordFailure(if (listenPort.number == PortNumber.PRIVATE) PRIVATE_PORT_TAKEN else PUBLIC_PORT_TAKEN)
        }
    }

    private fun isAddressOfThisPhone(address: String): Boolean = InetAddress.getByName(address).let {
        it.isLoopbackAddress || NetworkInterface.getByInetAddress(it) != null
    }

    private fun bindPublicListener(listener: PublicListener) {
        recordFailure.catchAndRecordFailure("Public listener failed to start") {
            holdOrMarkTaken(ListenPort.WEB_ADDRESS, tailnet ?: LocalHttpServer.LOOPBACK) { listener.bind(tailnet, publicPort) }
        }
    }

    companion object {
        internal const val PRIVATE_PORT_TAKEN = "Another app holds the private port"
        internal const val PUBLIC_PORT_TAKEN = "Another app holds the web address port"
        private const val END_GRACE_MS = 500L
        private const val STOP_GRACE_MS = 500L
        private const val STOP_TIMEOUT_MS = 2_000L
    }
}
