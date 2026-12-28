package receptor.core.connection

import receptor.core.FailureRecorder
import receptor.core.net.SitePattern
import java.net.URI
import java.net.URISyntaxException

@JvmInline
value class PublicOrigin private constructor(val host: String) {
    val base: String get() = "https://$host"

    companion object {
        fun findDirect(url: String?, recordFailure: FailureRecorder): PublicOrigin? {
            val uri = findBareOrigin(url, recordFailure) ?: return null
            val host = uri.host.lowercase()
            if (uri.rawAuthority != uri.host || '.' !in host || ':' in host) return null
            if (host.substringAfterLast('.').firstOrNull()?.isLetter() != true) return null
            if (SitePattern.normalizeHost(host) != host) return null
            return PublicOrigin(host)
        }

        internal fun findGateway(url: String?, recordFailure: FailureRecorder): PublicOrigin? =
            findBareOrigin(url, recordFailure)?.let { PublicOrigin(it.host.lowercase()) }

        private fun findBareOrigin(url: String?, recordFailure: FailureRecorder): URI? {
            val uri = try {
                URI(url?.trim().orEmpty())
            } catch (e: URISyntaxException) {
                recordFailure("Invalid HTTPS origin")
                return null
            }
            return uri.takeIf {
                it.scheme == "https" && it.host != null && it.userInfo == null && it.port == -1 &&
                    it.rawPath.orEmpty() in setOf("", "/") && it.rawQuery == null && it.rawFragment == null
            }
        }
    }
}
