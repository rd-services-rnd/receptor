package receptor.server.hosted

import java.io.IOException
import java.net.URI
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import receptor.core.FailureRecorder
import receptor.core.connection.RelayProposal
import receptor.server.http.readMetadataWithin

object RelayDiscovery {
    private const val TIMEOUT_MS = 10_000
    private const val MAX_BYTES = 4096L

    suspend fun check(proposal: RelayProposal, recordFailure: FailureRecorder): Boolean = withContext(Dispatchers.IO) {
        try {
            val url = URI(proposal.origin.base + RelayProposal.PATH).toURL()
            val connection = url.openConnection() as HttpsURLConnection
            try {
                connection.useCaches = false
                connection.instanceFollowRedirects = false
                connection.connectTimeout = TIMEOUT_MS
                connection.readTimeout = TIMEOUT_MS
                if (connection.responseCode != HttpsURLConnection.HTTP_OK) return@withContext false
                val bytes = connection.inputStream.use { readMetadataWithin(it, MAX_BYTES) }
                proposal.matches(bytes.decodeToString(), recordFailure)
            } finally {
                connection.disconnect()
            }
        } catch (_: IllegalArgumentException) {
            recordFailure("Invalid relay discovery response")
            false
        } catch (_: IOException) {
            recordFailure("Relay discovery request failed")
            false
        }
    }
}
