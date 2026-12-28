package receptor.server.http

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import receptor.core.FailureRecorder
import receptor.core.auth.ClientMetadataBody
import receptor.core.http.BodyLimit
import receptor.core.http.isPublicAddress
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.URI
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.HttpsURLConnection

class ClientMetadataFetch(
    private val recordFailure: FailureRecorder,
    private val totalTimeoutMs: Long = TOTAL_TIMEOUT_MS,
    private val resolve: (host: String) -> List<InetAddress> = { InetAddress.getAllByName(it).toList() },
    private val open: (url: URL) -> MetadataConnection = ::HttpsMetadataConnection,
) {
    interface MetadataConnection {
        fun openBody(): InputStream
        fun disconnect()
    }

    private class Attempt {
        val connection = AtomicReference<MetadataConnection>()
        val isTimedOut = AtomicBoolean(false)
    }

    suspend fun fetch(url: String): JsonObject? {
        val target = runCatching { URI(url).toURL() }
            .onFailure { recordFailure("OAuth client metadata address invalid") }.getOrNull() ?: return null
        val attempt = Attempt()
        val bytes = coroutineScope {
            val watchdog = launch(Dispatchers.IO) {
                delay(totalTimeoutMs)
                attempt.isTimedOut.set(true)
                attempt.connection.get()?.disconnect()
            }
            try {
                withContext(Dispatchers.IO) { readFromPublicHost(target, attempt) }
            } finally {
                watchdog.cancel()
            }
        } ?: return null
        return when (val body = ClientMetadataBody.parse(bytes.toString(Charsets.UTF_8), recordFailure)) {
            is ClientMetadataBody.Document -> body.metadata
            ClientMetadataBody.Invalid -> null
        }
    }

    private fun readFromPublicHost(target: URL, attempt: Attempt): ByteArray? {
        val addresses = runCatching { resolve(target.host) }
            .onFailure { recordFailure("OAuth client metadata lookup failed") }.getOrNull() ?: return null
        if (addresses.isEmpty() || !addresses.all { isPublicAddress(it.address) }) {
            recordFailure("OAuth client metadata host not public")
            return null
        }
        return runCatching {
            val connection = open(target)
            attempt.connection.set(connection)
            check(!attempt.isTimedOut.get()) { "metadata too slow" }
            try {
                connection.openBody().use { readMetadataWithin(it, BodyLimit.CLIENT_METADATA.maxBytes) }
            } finally {
                connection.disconnect()
            }
        }.onFailure { recordFailure("OAuth client metadata fetch failed") }.getOrNull()
    }

    private class HttpsMetadataConnection(url: URL) : MetadataConnection {
        private val connection = (url.openConnection() as HttpsURLConnection).apply {
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = false
            useCaches = false
            setRequestProperty("Accept", "application/json")
        }

        override fun openBody(): InputStream {
            require(connection.responseCode == HttpsURLConnection.HTTP_OK) { "metadata not found" }
            return connection.inputStream
        }

        override fun disconnect() = connection.disconnect()
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 5_000
        const val READ_TIMEOUT_MS = 5_000
        const val TOTAL_TIMEOUT_MS = 10_000L
    }
}

internal fun readMetadataWithin(input: InputStream, maxBytes: Long): ByteArray {
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    val out = ByteArrayOutputStream()
    while (true) {
        val n = input.read(buffer)
        if (n < 0) return out.toByteArray()
        out.write(buffer, 0, n)
        require(out.size() <= maxBytes) { "metadata too large" }
    }
}
