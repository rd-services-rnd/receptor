package receptor.server.hosted

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import receptor.core.files.DeviceTransfer
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.URLEncoder
import receptor.core.gateway.DeviceSet
import javax.net.ssl.HttpsURLConnection

object DeviceTransferClient {
    private const val CONNECT_MS = 15_000
    private const val READ_MS = 60_000

    private fun connect(url: String, proof: DeviceTransfer.Proof): HttpsURLConnection =
        (URI(url).toURL().openConnection() as HttpsURLConnection).apply {
            instanceFollowRedirects = false
            useCaches = false
            connectTimeout = CONNECT_MS
            readTimeout = READ_MS
            setRequestProperty(DeviceTransfer.PROOF, proof.value)
            setRequestProperty("Accept-Encoding", "identity")
        }

    suspend fun bind(origin: String, url: String, device: DeviceSet.Handle, proof: DeviceTransfer.Proof): DeviceTransfer.Link =
        withContext(Dispatchers.IO) {
            val connection = connect(origin + DeviceTransfer.PATH, proof)
            try {
                val form = "device=" + device.value + "&url=" + URLEncoder.encode(url, Charsets.UTF_8)
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                connection.setFixedLengthStreamingMode(form.length)
                connection.outputStream.use { it.write(form.toByteArray()) }
                if (connection.responseCode != HttpsURLConnection.HTTP_OK) throw IOException("Device unavailable")
                val reply = connection.inputStream.bufferedReader().use { it.readText() }
                DeviceTransfer.Link.find(origin, reply) ?: throw IOException("Invalid device link")
            } finally {
                connection.disconnect()
            }
        }

    suspend fun fetch(
        link: DeviceTransfer.Link,
        proof: DeviceTransfer.Proof,
        save: suspend (DeviceTransfer.FileInfo, InputStream) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val connection = connect(link.url, proof)
        try {
            if (connection.responseCode != HttpsURLConnection.HTTP_OK) throw IOException("File unavailable")
            val info = DeviceTransfer.FileInfo.find(
                connection.getHeaderField(DeviceTransfer.SOURCE).orEmpty(),
                connection.getHeaderField(DeviceTransfer.FILENAME).orEmpty(),
            ) ?: throw IOException("Invalid file reply")
            connection.inputStream.use { save(info, it) }
        } finally {
            connection.disconnect()
        }
    }
}
