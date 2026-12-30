package receptor.core.http

import receptor.core.connection.HostedKind
import receptor.core.wire.RuntimeHeartbeat

private class AddressBlock(private val prefix: IntArray, private val bits: Int) {
    fun contains(address: ByteArray): Boolean = (0 until bits).all { bit ->
        val mask = 0x80 ushr (bit % 8)
        (address[bit / 8].toInt() and mask) == (prefix.getOrElse(bit / 8) { 0 } and mask)
    }
}

private const val IPV4_BYTES = 4
private const val IPV6_BYTES = 16
private const val EMBEDDED_IPV4_OFFSET = 12

private val NON_PUBLIC_IPV4 = listOf(
    AddressBlock(intArrayOf(0), 8),
    AddressBlock(intArrayOf(10), 8),
    AddressBlock(intArrayOf(100, 64), 10),
    AddressBlock(intArrayOf(127), 8),
    AddressBlock(intArrayOf(169, 254), 16),
    AddressBlock(intArrayOf(172, 16), 12),
    AddressBlock(intArrayOf(192, 0, 0), 24),
    AddressBlock(intArrayOf(192, 0, 2), 24),
    AddressBlock(intArrayOf(192, 168), 16),
    AddressBlock(intArrayOf(198, 18), 15),
    AddressBlock(intArrayOf(198, 51, 100), 24),
    AddressBlock(intArrayOf(203, 0, 113), 24),
    AddressBlock(intArrayOf(224), 4),
    AddressBlock(intArrayOf(240), 4),
)

private val NON_PUBLIC_IPV6 = listOf(
    AddressBlock(intArrayOf(0xfc), 7),
    AddressBlock(intArrayOf(0xfe, 0x80), 10),
    AddressBlock(intArrayOf(0xfe, 0xc0), 10),
    AddressBlock(intArrayOf(0xff), 8),
    AddressBlock(intArrayOf(0x20, 0x01, 0x0d, 0xb8), 32),
    AddressBlock(intArrayOf(0x20, 0x01, 0, 0), 32),
    AddressBlock(intArrayOf(0, 0x64, 0xff, 0x9b, 0, 0x01), 48),
    AddressBlock(intArrayOf(0x01, 0, 0, 0, 0, 0, 0, 0), 64),
    AddressBlock(intArrayOf(0x3f, 0xff), 20),
)

private val SIX_TO_FOUR = AddressBlock(intArrayOf(0x20, 0x02), 16)
private const val SIX_TO_FOUR_IPV4_OFFSET = 2

private val IPV4_IN_IPV6 = listOf(
    AddressBlock(intArrayOf(), 96),
    AddressBlock(intArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0xff, 0xff), 96),
    AddressBlock(intArrayOf(0, 0x64, 0xff, 0x9b), 96),
)

fun isPublicAddress(address: ByteArray): Boolean = when (address.size) {
    IPV4_BYTES -> NON_PUBLIC_IPV4.none { it.contains(address) }
    IPV6_BYTES -> when {
        IPV4_IN_IPV6.any { it.contains(address) } -> isPublicAddress(address.copyOfRange(EMBEDDED_IPV4_OFFSET, IPV6_BYTES))
        SIX_TO_FOUR.contains(address) -> isPublicAddress(address.copyOfRange(SIX_TO_FOUR_IPV4_OFFSET, SIX_TO_FOUR_IPV4_OFFSET + IPV4_BYTES))
        else -> NON_PUBLIC_IPV6.none { it.contains(address) }
    }
    else -> false
}

data class PublicAddress(val url: String) {
    class Sources(
        val hostedKind: HostedKind,
        val savedHostedUrl: String,
        val reportedHostedUrl: String?,
        val hostedState: String = RuntimeHeartbeat.HOSTED_OFF,
    )

    companion object {
        private val UNUSABLE_HOSTED_STATES = setOf(RuntimeHeartbeat.HOSTED_FAILED, RuntimeHeartbeat.HOSTED_GIVEN_UP, RuntimeHeartbeat.HOSTED_NOT_LINKED)

        fun isOutOfReach(s: Sources): Boolean =
            s.hostedKind is HostedKind.Gateway && s.hostedState == RuntimeHeartbeat.HOSTED_FAILED && s.savedHostedUrl.isNotBlank()

        fun find(s: Sources): PublicAddress? {
            if (s.hostedKind !is HostedKind.Gateway) return null
            if (s.hostedState in UNUSABLE_HOSTED_STATES) return null
            return (s.reportedHostedUrl?.ifBlank { null } ?: s.savedHostedUrl.ifBlank { null })?.let(::PublicAddress)
        }
    }
}
