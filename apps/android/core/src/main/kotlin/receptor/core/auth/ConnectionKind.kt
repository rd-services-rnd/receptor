package receptor.core.auth

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentSettings

@Serializable
sealed interface ConnectionKind {
    fun permits(settings: AgentSettings): Boolean

    @Serializable @SerialName("oauth")
    data object OAuth : ConnectionKind {
        override fun permits(settings: AgentSettings) = true
    }

    @Serializable @SerialName("key")
    data class Key(val ceiling: String, val hash: String) : ConnectionKind {
        override fun permits(settings: AgentSettings): Boolean {
            val limit = AgentMode.find(ceiling) ?: return false
            return AccessKey.isModeAllowed(limit) && settings.isNarrowerOrEqual(limit.settings)
        }
    }
}

class AccessKey(val connection: Connection, val secret: String) {
    enum class Lifetime(val days: Int) {
        MONTH(30), DEFAULT(90), YEAR(365)
    }

    companion object {
        const val PREFIX = "rk_"
        private val pattern = Regex(PREFIX + "[A-Za-z0-9_-]{43}")
        fun isModeAllowed(mode: AgentMode): Boolean = mode != AgentMode.FULL_ACCESS

        fun appearsIn(value: String) = pattern.containsMatchIn(value)

        fun appearsIn(params: Map<String, String>) = params.any { appearsIn(it.key) || appearsIn(it.value) }
    }
}
