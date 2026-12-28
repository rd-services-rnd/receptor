package receptor.core.policy

data class EffectiveSwitches(val anyApp: Boolean, val code: Boolean, val asking: Boolean) {
    companion object {
        fun build(settings: AgentSettings): EffectiveSwitches = EffectiveSwitches(
            anyApp = settings.canAct,
            code = !settings.asksEveryStep,
            asking = settings.canAct && !settings.asksEveryStep,
        )
    }
}
