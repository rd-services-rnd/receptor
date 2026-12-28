package receptor.core.net

import java.net.IDN
import java.net.InetAddress
import java.util.Locale

enum class SitePatternError {
    EMPTY,
    HAS_SCHEME,
    HAS_PATH_OR_QUERY,
    BARE_WILDCARD,
    INVALID_WILDCARD,
    WILDCARD_ON_IP,
    WILDCARD_SINGLE_LABEL,
    INVALID_PORT,
    INVALID_HOST,
}

sealed interface SitePatternResult {
    data class Valid(val pattern: SitePattern) : SitePatternResult

    data class Invalid(val error: SitePatternError, val badPart: String? = null) : SitePatternResult
}

data class SitePattern(
    val host: String,
    val isWildcard: Boolean,
    val port: Int?,
    val isIpLiteral: Boolean,
    private val literalIpBytes: ByteArray? = null,
) {
    val canonical: String
        get() {
            val hostPart = when {
                isWildcard -> "*.$host"
                isIpLiteral && ':' in host && port != null -> "[$host]"
                else -> host
            }
            return if (port != null) "$hostPart:$port" else hostPart
        }

    val isSharedHostingWildcard: Boolean
        get() = isWildcard && host in SHARED_HOSTING_DOMAINS

    val isSharedHostingDomain: Boolean
        get() = !isIpLiteral && SHARED_HOSTING_DOMAINS.any { host == it || (host.length > it.length + 1 && host.endsWith(".$it")) }

    val isLocalOrTailnetName: Boolean
        get() = !isIpLiteral && !isWildcard && LOCAL_OR_TAILNET_SUFFIXES.any { host.endsWith(it) }

    fun matchesPort(targetPort: Int): Boolean =
        if (port != null) targetPort == port else targetPort in DEFAULT_PORTS

    fun matches(targetHost: String, targetPort: Int): Boolean {
        if (!matchesPort(targetPort)) return false
        val normalized = normalizeTargetHost(targetHost) ?: return false
        if (isIpLiteral) return normalized.isIpLiteral && normalized.host == host
        if (normalized.isIpLiteral) return false
        return if (isWildcard) isSubdomain(normalized.host) else normalized.host == host
    }

    fun overlaps(other: SitePattern): Boolean {
        if (port != null && !other.matchesPort(port)) return false
        if (other.port != null && !matchesPort(other.port)) return false
        return when {
            isWildcard && other.isWildcard -> host == other.host || isSubdomain(other.host) || other.isSubdomain(host)
            isWildcard -> !other.isIpLiteral && isSubdomain(other.host)
            other.isWildcard -> !isIpLiteral && other.isSubdomain(host)
            else -> host == other.host
        }
    }

    private fun isSubdomain(targetHost: String): Boolean =
        targetHost.length > host.length + 1 && targetHost.endsWith(".$host")

    fun matchesResolvedIp(resolvedBytes: ByteArray): Boolean =
        isIpLiteral && literalIpBytes != null && literalIpBytes.contentEquals(resolvedBytes)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SitePattern) return false
        return host == other.host && isWildcard == other.isWildcard && port == other.port && isIpLiteral == other.isIpLiteral
    }

    override fun hashCode(): Int {
        var result = host.hashCode()
        result = 31 * result + isWildcard.hashCode()
        result = 31 * result + (port ?: 0)
        result = 31 * result + isIpLiteral.hashCode()
        return result
    }

    override fun toString(): String = canonical

    private class NormalizedHost(val host: String, val isIpLiteral: Boolean, val ipBytes: ByteArray? = null)

    companion object {
        val DEFAULT_PORTS: Set<Int> = setOf(443, 80)
        const val MIN_PORT = 1
        const val MAX_PORT = 65535
        private const val MAX_HOST_LENGTH = 253
        private const val MAX_LABEL_LENGTH = 63
        private val PATH_CHARS = charArrayOf('/', '?', '#')

        private val LOCAL_OR_TAILNET_SUFFIXES = listOf(".local", ".lan", ".home.arpa", ".internal", ".ts.net")

        private val SHARED_HOSTING_DOMAINS = setOf(
            "amazonaws.com",
            "appspot.com",
            "azurewebsites.net",
            "cloudfront.net",
            "firebaseapp.com",
            "fly.dev",
            "github.io",
            "herokuapp.com",
            "netlify.app",
            "ngrok-free.app",
            "ngrok.io",
            "onrender.com",
            "pages.dev",
            "railway.app",
            "run.app",
            "s3.amazonaws.com",
            "storage.googleapis.com",
            "vercel.app",
            "web.app",
            "workers.dev",
        )

        fun forTarget(host: String, port: Int): SitePattern? {
            if (port !in MIN_PORT..MAX_PORT) return null
            val trimmed = host.trim()
            if (trimmed.isEmpty()) return null
            val unbracketed = trimmed.removePrefix("[").removeSuffix("]")
            val raw = when {
                port in DEFAULT_PORTS -> unbracketed
                ':' in unbracketed -> "[$unbracketed]:$port"
                else -> "$unbracketed:$port"
            }
            val parsed = (parse(raw) as? SitePatternResult.Valid)?.pattern ?: return null
            return parsed.takeUnless { it.isWildcard }
        }

        fun normalizeHost(raw: String): String? = normalizeTargetHost(raw)?.host

        fun isIpLiteralHost(raw: String): Boolean = normalizeTargetHost(raw)?.isIpLiteral == true

        fun parse(raw: String): SitePatternResult {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return SitePatternResult.Invalid(SitePatternError.EMPTY)
            val schemeIndex = trimmed.indexOf("://")
            if (schemeIndex >= 0) {
                return SitePatternResult.Invalid(SitePatternError.HAS_SCHEME, trimmed.substring(0, schemeIndex + 3))
            }
            val pathIndex = trimmed.indexOfAny(PATH_CHARS)
            if (pathIndex >= 0) {
                return SitePatternResult.Invalid(SitePatternError.HAS_PATH_OR_QUERY, trimmed.substring(pathIndex))
            }
            if (trimmed.any { it.isISOControl() || it.isWhitespace() } || '@' in trimmed) {
                return SitePatternResult.Invalid(SitePatternError.INVALID_HOST)
            }
            val (rawHost, port, portError) = splitHostAndPort(trimmed)
            if (portError != null) return SitePatternResult.Invalid(portError)
            if (rawHost == "*" || rawHost == "*.") return SitePatternResult.Invalid(SitePatternError.BARE_WILDCARD)
            val isWildcard = rawHost.startsWith("*.")
            val hostBody = if (isWildcard) rawHost.removePrefix("*.") else rawHost
            if ('*' in hostBody) return SitePatternResult.Invalid(SitePatternError.INVALID_WILDCARD)
            val normalized = normalizeTargetHost(hostBody) ?: return SitePatternResult.Invalid(SitePatternError.INVALID_HOST)
            if (isWildcard && normalized.isIpLiteral) return SitePatternResult.Invalid(SitePatternError.WILDCARD_ON_IP)
            if (isWildcard && '.' !in normalized.host) return SitePatternResult.Invalid(SitePatternError.WILDCARD_SINGLE_LABEL)
            return SitePatternResult.Valid(SitePattern(normalized.host, isWildcard, port, normalized.isIpLiteral, normalized.ipBytes))
        }

        private data class HostPortSplit(val host: String, val port: Int?, val error: SitePatternError?)

        private fun splitHostAndPort(input: String): HostPortSplit {
            if (input.startsWith("[")) {
                val close = input.indexOf(']')
                if (close <= 1) return HostPortSplit("", null, SitePatternError.INVALID_HOST)
                val host = input.substring(1, close)
                val rest = input.substring(close + 1)
                if (rest.isEmpty()) return HostPortSplit(host, null, null)
                if (!rest.startsWith(":")) return HostPortSplit("", null, SitePatternError.INVALID_HOST)
                val port = parsePort(rest.substring(1)) ?: return HostPortSplit("", null, SitePatternError.INVALID_PORT)
                return HostPortSplit(host, port, null)
            }
            val firstColon = input.indexOf(':')
            if (firstColon < 0) return HostPortSplit(input, null, null)
            val lastColon = input.lastIndexOf(':')
            if (firstColon != lastColon) return HostPortSplit(input, null, null)
            val host = input.substring(0, firstColon)
            val port = parsePort(input.substring(firstColon + 1)) ?: return HostPortSplit("", null, SitePatternError.INVALID_PORT)
            return HostPortSplit(host, port, null)
        }

        private fun parsePort(raw: String): Int? {
            if (raw.isEmpty() || !raw.all { it in '0'..'9' }) return null
            return raw.toIntOrNull()?.takeIf { it in MIN_PORT..MAX_PORT }
        }

        private fun normalizeTargetHost(raw: String): NormalizedHost? {
            val trimmed = raw.trim().removePrefix("[").removeSuffix("]")
            if (trimmed.isEmpty() || trimmed.any { it.isISOControl() || it.isWhitespace() }) return null
            parseIpv4(trimmed)?.let { bytes ->
                return NormalizedHost(bytes.joinToString(".") { (it.toInt() and 0xff).toString() }, isIpLiteral = true, ipBytes = bytes)
            }
            if (':' in trimmed) {
                val bytes = parseIpv6(trimmed) ?: return null
                return NormalizedHost(InetAddress.getByAddress(bytes).hostAddress.lowercase(Locale.ROOT), isIpLiteral = true, ipBytes = bytes)
            }
            val stripped = if (trimmed.endsWith(".")) trimmed.dropLast(1) else trimmed
            if (stripped.isEmpty() || stripped.startsWith(".") || ".." in stripped) return null
            val ascii = try {
                IDN.toASCII(stripped, IDN.USE_STD3_ASCII_RULES).lowercase(Locale.ROOT)
            } catch (e: IllegalArgumentException) {
                return null
            }
            if (ascii.isEmpty() || ascii.length > MAX_HOST_LENGTH) return null
            val labels = ascii.split('.')
            if (labels.any { !isValidDnsLabel(it) }) return null
            if (labels.last().all { it in '0'..'9' }) return null
            return NormalizedHost(ascii, isIpLiteral = false)
        }

        private fun isValidDnsLabel(label: String): Boolean =
            label.isNotEmpty() &&
                label.length <= MAX_LABEL_LENGTH &&
                !label.startsWith('-') &&
                !label.endsWith('-') &&
                label.all { it in 'a'..'z' || it in '0'..'9' || it == '-' }

        private fun parseIpv4(text: String): ByteArray? {
            val parts = text.split('.')
            if (parts.size != 4) return null
            val out = ByteArray(4)
            for (i in 0 until 4) {
                val part = parts[i]
                if (part.isEmpty() || part.length > 3 || !part.all { it in '0'..'9' }) return null
                if (part.length > 1 && part.startsWith('0')) return null
                val value = part.toIntOrNull() ?: return null
                if (value !in 0..255) return null
                out[i] = value.toByte()
            }
            return out
        }

        private fun parseIpv6(text: String): ByteArray? {
            if ('%' in text || '.' in text.substringBeforeLast(':')) return null
            val doubleColon = text.indexOf("::")
            if (doubleColon >= 0 && text.indexOf("::", doubleColon + 2) >= 0) return null
            val parts = if (doubleColon >= 0) {
                val left = text.substring(0, doubleColon).takeIf { it.isNotEmpty() }?.split(':') ?: emptyList()
                val right = text.substring(doubleColon + 2).takeIf { it.isNotEmpty() }?.split(':') ?: emptyList()
                left to right
            } else {
                text.split(':') to null
            }
            val leftGroups = parseIpv6Groups(parts.first) ?: return null
            val rightGroups = parts.second?.let(::parseIpv6Groups)
            if (parts.second != null && rightGroups == null) return null
            val groups = if (rightGroups != null) {
                val missing = 8 - leftGroups.size - rightGroups.size
                if (missing < 1) return null
                leftGroups + List(missing) { 0 } + rightGroups
            } else {
                if (leftGroups.size != 8) return null
                leftGroups
            }
            val out = ByteArray(16)
            for (i in 0 until 8) {
                out[i * 2] = ((groups[i] ushr 8) and 0xff).toByte()
                out[i * 2 + 1] = (groups[i] and 0xff).toByte()
            }
            return out
        }

        private fun parseIpv6Groups(tokens: List<String>): List<Int>? {
            val out = mutableListOf<Int>()
            for ((index, token) in tokens.withIndex()) {
                if ('.' in token) {
                    if (index != tokens.lastIndex) return null
                    val v4 = parseIpv4(token) ?: return null
                    out += ((v4[0].toInt() and 0xff) shl 8) or (v4[1].toInt() and 0xff)
                    out += ((v4[2].toInt() and 0xff) shl 8) or (v4[3].toInt() and 0xff)
                } else {
                    if (token.isEmpty() || token.length > 4 || !token.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
                    out += token.toInt(16)
                }
            }
            return out
        }
    }
}
