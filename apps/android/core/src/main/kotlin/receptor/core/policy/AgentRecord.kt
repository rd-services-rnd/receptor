package receptor.core.policy

data class AgentRecord(val choice: ModeChoice, val settings: AgentSettings) {
    val view: ModeView get() = ModeView.resolve(choice, settings)

    companion object {
        fun build(mode: AgentMode): AgentRecord = AgentRecord(ModeChoice.Named(mode), mode.settings)
    }
}
