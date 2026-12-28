package receptor.core.http

import receptor.core.wire.TrafficPath

class HostAllowList private constructor(
    private val directHosts: Set<DirectHost>,
    private val tailnetOnlyHosts: Set<DirectHost>,
) {
    private val origins: Set<String> = (directHosts + tailnetOnlyHosts).map { it.toBase() }.toSet()

    fun admit(input: HttpOriginInput): HostAdmission {
        val base = findDirectBase(input.requestHost) ?: findTailnetOnlyBase(input.requestHost).takeIf { input.isTailnet }
        val path = if (input.isTailnet) TrafficPath.TAILNET else TrafficPath.LOCAL
        return base?.let { HostAdmission.Admitted(it, path) } ?: HostAdmission.Refused
    }

    fun isOriginAllowed(origin: String): Boolean = origin.trim().trimEnd('/').lowercase() in origins

    private fun findDirectBase(host: String): String? = parseDirectHost(host)?.takeIf { it in directHosts }?.toBase()

    private fun findTailnetOnlyBase(host: String): String? = parseDirectHost(host)?.takeIf { it in tailnetOnlyHosts }?.toBase()

    private data class DirectHost(val name: String, val port: Int) {
        fun toBase() = if (port == HTTP_PORT) "http://$name" else "http://$name:$port"
    }

    companion object {
        private const val HTTP_PORT = 80
        private val LOOPBACK_NAMES = listOf("127.0.0.1", "localhost")

        fun build(port: Int, tailnetAddress: String?, tailnetName: String?): HostAllowList {
            val fullName = tailnetName?.trim()?.lowercase()?.trimEnd('.')?.takeIf { it.contains('.') }
            return HostAllowList(
                (LOOPBACK_NAMES + listOfNotNull(tailnetAddress, fullName)).mapNotNull { toDirectHost(it, port) }.toSet(),
                listOfNotNull(fullName?.substringBefore('.')).mapNotNull { toDirectHost(it, port) }.toSet(),
            )
        }

        private fun toDirectHost(name: String, port: Int): DirectHost? =
            name.trim().lowercase().takeIf { it.isNotEmpty() }?.let { DirectHost(it, port) }

        private fun parseDirectHost(host: String): DirectHost? {
            val value = host.trim().lowercase().takeIf { it.isNotEmpty() } ?: return null
            val portSeparator = value.lastIndexOf(':').takeIf { it > value.lastIndexOf(']') } ?: return DirectHost(value, HTTP_PORT)
            val port = value.substring(portSeparator + 1).toIntOrNull() ?: return null
            return DirectHost(value.substring(0, portSeparator), port)
        }
    }
}
