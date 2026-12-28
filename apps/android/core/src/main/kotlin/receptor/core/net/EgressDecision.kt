package receptor.core.net

import receptor.core.http.isPublicAddress
import receptor.core.policy.InternetAccess

enum class EgressBlockReason(val key: String) {
    INTERNET_OFF("internet_off"),
    ON_BLOCKED_LIST("blocked_list"),
    NOT_ALLOWED("not_allowed"),
    DECLINED("declined"),
    NO_ANSWER("no_answer"),
    PAUSED("paused"),
    SNI_MISMATCH("sni_mismatch"),
    HOST_MISMATCH("host_mismatch"),
    DISALLOWED_ADDRESS("disallowed_address"),
    INVALID_TARGET("invalid_target"),
    ;

    val canOfferAllowFix: Boolean
        get() = this == ON_BLOCKED_LIST || this == NOT_ALLOWED || this == DECLINED || this == NO_ANSWER

    companion object {
        fun find(key: String?): EgressBlockReason? = entries.firstOrNull { it.key == key }
    }
}

sealed interface EgressVerdict {
    data class Allowed(val matched: SitePattern?) : EgressVerdict

    data class Ask(val host: String, val port: Int, val suggested: SitePattern) : EgressVerdict

    data class Blocked(val reason: EgressBlockReason) : EgressVerdict
}

object EgressDecision {
    private const val HTTPS_PORT = 443
    private val LOCAL_IPV4_PREFIXES = listOf(
        Prefix(intArrayOf(10), 8),
        Prefix(intArrayOf(100, 64), 10),
        Prefix(intArrayOf(172, 16), 12),
        Prefix(intArrayOf(192, 168), 16),
    )
    private val LOCAL_IPV6_ULA = Prefix(intArrayOf(0xfc), 7)

    fun decide(
        access: InternetAccess,
        allowedSites: List<SitePattern>,
        blockedSites: List<SitePattern>,
        host: String,
        port: Int,
    ): EgressVerdict {
        val suggested = SitePattern.forTarget(host, port) ?: return EgressVerdict.Blocked(EgressBlockReason.INVALID_TARGET)
        return when (access) {
            InternetAccess.OFF -> EgressVerdict.Blocked(EgressBlockReason.INTERNET_OFF)
            InternetAccess.ANY_SITE -> EgressVerdict.Allowed(matched = null)
            InternetAccess.ALLOWED_SITES -> {
                if (blockedSites.any { it.matches(suggested.host, port) }) {
                    return EgressVerdict.Blocked(EgressBlockReason.ON_BLOCKED_LIST)
                }
                val matched = allowedSites.firstOrNull { it.matches(suggested.host, port) }
                if (matched != null) EgressVerdict.Allowed(matched)
                else EgressVerdict.Ask(suggested.host, port, suggested)
            }
        }
    }

    fun checkTlsName(askedHost: String, hello: TlsInspection.Parsed): EgressBlockReason? {
        val normalizedAsked = SitePattern.normalizeHost(askedHost) ?: return EgressBlockReason.INVALID_TARGET
        if (hello.hidesServerName) return EgressBlockReason.SNI_MISMATCH
        if (hello.serverName == null) {
            return if (SitePattern.isIpLiteralHost(normalizedAsked)) null else EgressBlockReason.SNI_MISMATCH
        }
        val normalizedSni = SitePattern.normalizeHost(hello.serverName) ?: return EgressBlockReason.SNI_MISMATCH
        return if (normalizedSni == normalizedAsked) null else EgressBlockReason.SNI_MISMATCH
    }

    fun checkHttpHost(askedHost: String, askedPort: Int, httpHostHeader: String?): EgressBlockReason? {
        val normalizedAsked = SitePattern.normalizeHost(askedHost) ?: return EgressBlockReason.INVALID_TARGET
        if (httpHostHeader.isNullOrBlank()) return EgressBlockReason.HOST_MISMATCH
        val parsed = (SitePattern.parse(httpHostHeader) as? SitePatternResult.Valid)?.pattern ?: return EgressBlockReason.HOST_MISMATCH
        if (parsed.isWildcard) return EgressBlockReason.HOST_MISMATCH
        if (parsed.host != normalizedAsked) return EgressBlockReason.HOST_MISMATCH
        if (parsed.port != null && parsed.port != askedPort) return EgressBlockReason.HOST_MISMATCH
        return null
    }

    fun checkUnnamedProtocol(askedPort: Int): EgressBlockReason? = when (askedPort) {
        HTTPS_PORT -> EgressBlockReason.SNI_MISMATCH
        in SitePattern.DEFAULT_PORTS -> EgressBlockReason.HOST_MISMATCH
        else -> null
    }

    fun isAllowedAddress(matched: SitePattern?, resolvedBytes: ByteArray): Boolean {
        if (isPublicAddress(resolvedBytes)) return true
        if (matched == null) return false
        if (matched.matchesResolvedIp(resolvedBytes)) return true
        if (matched.isLocalOrTailnetName && isPrivateOrTailnetAddress(resolvedBytes)) return true
        return false
    }

    private fun isPrivateOrTailnetAddress(address: ByteArray): Boolean = when (address.size) {
        4 -> LOCAL_IPV4_PREFIXES.any { it.contains(address) }
        16 -> LOCAL_IPV6_ULA.contains(address)
        else -> false
    }

    private class Prefix(private val bytes: IntArray, private val bits: Int) {
        fun contains(address: ByteArray): Boolean = (0 until bits).all { bit ->
            val mask = 0x80 ushr (bit % 8)
            (address[bit / 8].toInt() and mask) == (bytes.getOrElse(bit / 8) { 0 } and mask)
        }
    }
}
