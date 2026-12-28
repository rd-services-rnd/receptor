package receptor.server.direct

import receptor.core.FailureRecorder
import receptor.core.catchAndRecordFailure
import receptor.core.http.isTailnetAddress
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

private val VPN_INTERFACE_PREFIXES = listOf("tun", "tailscale")

fun findTailnetName(ip: String, recordFailure: FailureRecorder): String? =
    recordFailure.catchAndRecordFailure("Tailnet name lookup failed") {
        InetAddress.getByName(ip).canonicalHostName.takeIf { it != ip && it.contains('.') }?.trimEnd('.')
    }.getOrNull()

fun findTailnetAddress(recordFailure: FailureRecorder): String? =
    recordFailure.catchAndRecordFailure("Tailnet address lookup failed") {
        val addresses = NetworkInterface.getNetworkInterfaces().toList().map { it.name to it.inetAddresses.toList() }
        findTailnetAddress(addresses, recordFailure)
    }.getOrNull()

internal fun findTailnetAddress(addressesByInterface: List<Pair<String, List<InetAddress>>>, recordFailure: FailureRecorder): String? {
    val (vpn, other) = addressesByInterface.partition { (name, _) -> isVpnInterface(name) }
    findTailnetRangeAddress(vpn)?.let { return it }
    if (findTailnetRangeAddress(other) != null) recordFailure("Address in the Tailscale range refused: not on a VPN interface")
    return null
}

private fun findTailnetRangeAddress(addressesByInterface: List<Pair<String, List<InetAddress>>>): String? =
    addressesByInterface.flatMap { (_, addresses) -> addresses.filterIsInstance<Inet4Address>() }
        .map { it.hostAddress!! }
        .firstOrNull(::isTailnetAddress)

private fun isVpnInterface(name: String): Boolean = VPN_INTERFACE_PREFIXES.any(name::startsWith)
