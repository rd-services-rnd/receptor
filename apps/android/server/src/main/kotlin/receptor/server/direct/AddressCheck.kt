package receptor.server.direct

import java.net.HttpURLConnection
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import java.util.Base64
import java.net.URI
import java.net.UnknownHostException
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.FailureRecorder
import receptor.core.ReceptorJson
import receptor.core.connection.PublicOrigin
import receptor.server.http.Discovery
import receptor.server.http.readMetadataWithin

enum class AddressCheck {
    REACHED, DNS, TLS, WRONG_HOST, NO_ANSWER;

    companion object {
        private const val TIMEOUT_MS = 10_000
        private const val MAX_BYTES = 16 * 1024

        const val KEY = "address_check_key"
        const val PARAM = "check"

        fun proof(key: String, challenge: String): String {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(key.toByteArray(), mac.algorithm))
            return Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal(challenge.toByteArray()))
        }

        suspend fun fetch(origin: PublicOrigin, challenge: String, expected: String, recordFailure: FailureRecorder): AddressCheck =
            withContext(Dispatchers.IO) {
                try {
                    val url = URI(origin.base + Discovery.RESOURCE.paths.first() + "?$PARAM=$challenge").toURL()
                    val connection = url.openConnection() as HttpsURLConnection
                    try {
                        connection.useCaches = false
                        connection.instanceFollowRedirects = false
                        connection.connectTimeout = TIMEOUT_MS
                        connection.readTimeout = TIMEOUT_MS
                        when (connection.responseCode) {
                            HttpURLConnection.HTTP_OK -> {
                                val bytes = connection.inputStream.use { readMetadataWithin(it, MAX_BYTES.toLong()) }
                                verify(bytes.decodeToString(), origin, expected, recordFailure)
                            }
                            in 500..599, 429 -> NO_ANSWER
                            else -> WRONG_HOST
                        }
                    } finally {
                        connection.disconnect()
                    }
                } catch (e: Exception) {
                    recordFailure("Web address check failed")
                    classify(e)
                }
            }

        internal fun classify(e: Exception): AddressCheck = when (e) {
            is UnknownHostException -> DNS
            is SSLException -> TLS
            else -> NO_ANSWER
        }

        internal fun verify(body: String, origin: PublicOrigin, expected: String, recordFailure: FailureRecorder): AddressCheck {
            val document = try {
                ReceptorJson.parseToJsonElement(body) as? JsonObject
            } catch (e: IllegalArgumentException) {
                recordFailure("Invalid address discovery reply")
                return WRONG_HOST
            }
            if (document?.get("resource") != JsonPrimitive("${origin.base}/mcp")) return WRONG_HOST
            return if (document[PARAM] == JsonPrimitive(expected)) REACHED else WRONG_HOST
        }
    }
}
