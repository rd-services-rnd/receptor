package receptor.server.direct

import java.io.File
import java.net.InetAddress
import java.net.Socket
import java.nio.file.Files
import java.security.KeyStore
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManagerFactory
import receptor.server.http.LocalHttpServer

internal class DirectTlsProxy(private val host: String) : AutoCloseable {
    private val tls = createContext()
    private val listener = tls.serverSocketFactory.createServerSocket(0, 1, InetAddress.getLoopbackAddress())

    fun send(port: Int, request: String): String {
        val bytes = request.toByteArray()
        val forwarded = CompletableFuture.runAsync {
            listener.accept().use { front ->
                front.soTimeout = TIMEOUT_MS
                Socket(LocalHttpServer.LOOPBACK, port).use { backend ->
                    backend.soTimeout = TIMEOUT_MS
                    backend.getOutputStream().write(front.getInputStream().readNBytes(bytes.size))
                    backend.getInputStream().copyTo(front.getOutputStream())
                }
            }
        }
        val socket = Socket(listener.inetAddress, listener.localPort)
        val response = (tls.socketFactory.createSocket(socket, host, listener.localPort, true) as SSLSocket).use {
            it.soTimeout = TIMEOUT_MS
            it.sslParameters = it.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
            it.getOutputStream().write(bytes)
            it.getInputStream().readBytes().decodeToString()
        }
        forwarded.get(TIMEOUT_MS.toLong(), TimeUnit.MILLISECONDS)
        return response
    }

    private fun createContext(): SSLContext {
        val directory = Files.createTempDirectory("direct-tls").toFile()
        val file = File(directory, "server.p12")
        val password = UUID.randomUUID().toString()
        val store = KeyStore.getInstance("PKCS12")
        try {
            val tool = File(System.getProperty("java.home"), "bin/keytool")
            val command = ProcessBuilder(tool.absolutePath, "-genkeypair", "-alias", "front", "-keyalg", "EC",
                "-dname", "CN=$host", "-ext", "SAN=dns:$host", "-keystore", file.absolutePath,
                "-storetype", "PKCS12", "-storepass:env", "TEST_STORE_PASSWORD")
            command.environment()["TEST_STORE_PASSWORD"] = password
            check(command.start().waitFor() == 0)
            file.inputStream().use { store.load(it, password.toCharArray()) }
        } finally {
            directory.deleteRecursively()
        }
        val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, password.toCharArray()) }
        val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(store) }
        return SSLContext.getInstance("TLS").apply { init(keys.keyManagers, trust.trustManagers, null) }
    }

    override fun close() = listener.close()

    private companion object {
        const val TIMEOUT_MS = 10_000
    }
}
