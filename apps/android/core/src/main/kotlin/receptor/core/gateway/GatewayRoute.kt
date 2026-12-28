package receptor.core.gateway

import receptor.core.remote.RelayPhoneId

@JvmInline
value class GatewayRoute private constructor(val prefix: String) {
    fun buildRouted(value: String): String = prefix + value

    companion object {
        private val PREFIX = Regex("^${RelayPhoneId.FORMAT}\\.[0-9a-f]{32}\\.$")

        fun parse(text: String): GatewayRoute? = if (PREFIX.matches(text)) GatewayRoute(text) else null
    }
}
