package receptor.core.auth

import java.net.URLDecoder
import java.util.Base64

class BasicCredentials private constructor(val clientId: String, val secret: String) {
    fun toPair() = clientId to secret

    companion object {
        fun parse(header: String?, recordInputFailure: (String) -> Unit): BasicCredentials? {
            if (header == null || !header.startsWith("Basic ", ignoreCase = true)) return null
            val decoded = try {
                String(Base64.getDecoder().decode(header.substring(6).trim()))
            } catch (e: Exception) {
                recordInputFailure("Invalid OAuth Basic encoding")
                return null
            }
            val separator = decoded.indexOf(':')
            if (separator < 0) return null
            return BasicCredentials(
                URLDecoder.decode(decoded.substring(0, separator), Charsets.UTF_8),
                URLDecoder.decode(decoded.substring(separator + 1), Charsets.UTF_8),
            )
        }
    }
}
