package receptor.core.policy

sealed interface ModeChoice {
    val key: String

    data class Named(val mode: AgentMode) : ModeChoice {
        override val key: String get() = mode.key
    }

    data object Custom : ModeChoice {
        override val key: String get() = CUSTOM_KEY
    }

    companion object {
        const val CUSTOM_KEY = "custom"
        const val STATUS_KEY = "mode"

        fun find(key: String): ModeChoice? = if (key == CUSTOM_KEY) Custom else AgentMode.find(key)?.let(::Named)
    }
}
