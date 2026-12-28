package receptor.core.gateway

import receptor.core.findWholeNumber
import receptor.core.findText
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.ReceptorJson

sealed interface GatewayLinkCode {
    val wireResult: String

    data class Issued(val code: String, val expiresInSeconds: Long) : GatewayLinkCode {
        override val wireResult get() = ISSUED

        fun toExpiresAtMs(answeredAtMs: Long): Long = answeredAtMs + expiresInSeconds * MS_PER_SECOND

        fun isBeforeExpiry(answeredAtMs: Long, nowMs: Long): Boolean = nowMs < toExpiresAtMs(answeredAtMs)
    }

    data object GatewayOff : GatewayLinkCode {
        override val wireResult get() = OFF
    }

    data object Refused : GatewayLinkCode {
        override val wireResult get() = REFUSED
    }

    data object Failed : GatewayLinkCode {
        override val wireResult get() = FAILED
    }

    fun toWire(): JsonObject = buildJsonObject {
        put(RESULT, wireResult)
        if (this@GatewayLinkCode is Issued) {
            put(CODE, code)
            put(EXPIRES_IN_SECONDS, expiresInSeconds)
        }
    }

    companion object {
        const val PATH = "/v1/phone/link-code"
        const val LINK_PAGE_PATH = "/link"
        private const val ISSUED = "issued"
        private const val OFF = "off"
        private const val REFUSED = "refused"
        private const val FAILED = "failed"
        private const val RESULT = "result"
        private const val CODE = "code"
        private const val EXPIRES_IN_SECONDS = "expiresInSeconds"
        private const val MS_PER_SECOND = 1_000L
        private const val MAX_LIFETIME_S = 24 * 60 * 60L
        private const val HTTP_OK = 200
        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_NOT_FOUND = 404
        private val CODE_SHAPE = Regex("^[0-9A-HJKMNP-TV-Z]{4}(-[0-9A-HJKMNP-TV-Z]{4}){2}$")

        fun parseReply(status: Int, body: String): GatewayLinkCode = when (status) {
            HTTP_OK -> parseIssuedReply(body) ?: Failed
            HTTP_UNAUTHORIZED -> Refused
            HTTP_NOT_FOUND -> GatewayOff
            else -> Failed
        }

        fun parseWire(fields: JsonObject): GatewayLinkCode = when (fields.findText(RESULT)) {
            ISSUED -> parseIssued(fields)
            OFF -> GatewayOff
            REFUSED -> Refused
            else -> null
        } ?: Failed

        private fun parseIssuedReply(body: String): Issued? =
            runCatching { ReceptorJson.parseToJsonElement(body) as? JsonObject }.getOrNull()?.let(::parseIssued)

        private fun parseIssued(fields: JsonObject): Issued? =
            buildIssued(fields.findText(CODE), fields.findWholeNumber(EXPIRES_IN_SECONDS))

        private fun buildIssued(code: String?, expiresInSeconds: Long?): Issued? {
            if (code == null || !CODE_SHAPE.matches(code)) return null
            if (expiresInSeconds == null || expiresInSeconds !in 1..MAX_LIFETIME_S) return null
            return Issued(code, expiresInSeconds)
        }
    }
}
