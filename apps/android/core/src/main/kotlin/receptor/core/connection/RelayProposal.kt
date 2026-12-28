package receptor.core.connection

import java.util.Base64
import kotlinx.serialization.json.JsonObject
import receptor.core.FailureRecorder
import receptor.core.ReceptorJson
import receptor.core.findText
import receptor.core.findWholeNumber
import receptor.core.gateway.GatewaySignIn
import receptor.core.prefs.StoredKey

class RelayProposal private constructor(val origin: PublicOrigin, private val publicKey: String, val choice: RelayChoice) {
    val fingerprint = (choice.sequenceKey as StoredKey.RelaySequence).digest.take(24).chunked(4).joinToString(" ")
    fun toStored() = origin.base + "\n" + publicKey

    fun matches(body: String, recordFailure: FailureRecorder): Boolean {
        val document = try {
            ReceptorJson.parseToJsonElement(body) as? JsonObject ?: return false
        } catch (_: IllegalArgumentException) {
            recordFailure("Invalid relay discovery document")
            return false
        }
        return document.keys == FIELDS && document.findWholeNumber("version") == VERSION &&
            document.findText("origin") == origin.base && document.findText("publicKey") == publicKey
    }

    companion object {
        const val VERSION = 1L
        const val PATH = "/.well-known/receptor-relay"
        const val PREFIX = "${GatewaySignIn.APP_SCHEME}://relay/"
        const val MAX_LINK_CHARS = 512
        val FIELDS = setOf("version", "origin", "publicKey")
        private val LINK = Regex("v$VERSION/([a-z0-9.-]{1,253})/([A-Za-z0-9_-]{121}[AQgw])")

        fun find(link: String, receptorKey: String, recordFailure: FailureRecorder): RelayProposal? {
            if (!link.startsWith(PREFIX) || link.length > MAX_LINK_CHARS) return null
            val (host, encoded) = LINK.matchEntire(link.removePrefix(PREFIX))?.destructured ?: return null
            val origin = PublicOrigin.findDirect("https://$host", recordFailure) ?: return null
            val key = Base64.getEncoder().encodeToString(Base64.getUrlDecoder().decode(encoded))
            return try {
                RelayProposal(origin, key, RelayChoice.parseIndependent(origin, key, receptorKey))
            } catch (_: IllegalArgumentException) {
                recordFailure("Refused relay address or key")
                null
            }
        }
    }
}
