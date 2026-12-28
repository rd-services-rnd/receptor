package receptor.core.policy

sealed interface ModeView {
    val key: String

    data class Named(val mode: AgentMode) : ModeView {
        override val key: String get() = mode.key
    }

    data class Custom(val sameAs: AgentMode?) : ModeView {
        override val key: String get() = ModeChoice.CUSTOM_KEY
    }

    companion object {
        fun resolve(choice: ModeChoice, settings: AgentSettings): ModeView {
            val match = AgentMode.findMatch(settings)
            return if (match != null && choice == ModeChoice.Named(match)) Named(match) else Custom(match)
        }
    }
}
