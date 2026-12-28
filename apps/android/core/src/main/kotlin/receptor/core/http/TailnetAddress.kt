package receptor.core.http

fun isTailnetAddress(ip: String): Boolean {
    val octets = ip.split('.')
    if (octets.size != 4) return false
    val parts = octets.map { octet ->
        if (octet.any { it !in '0'..'9' }) return false
        octet.toIntOrNull()?.takeIf { it in 0..255 } ?: return false
    }
    return parts[0] == 100 && parts[1] in 64..127
}
