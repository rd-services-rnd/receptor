package receptor.core.policy

import receptor.core.modules.pin.SavedPinList
import receptor.core.prefs.StoredSwitch

object RiskSummary {
    data class Agent(val name: String, val settings: AgentSettings)

    val SAVED_APP_PIN_LEVEL = RiskLevel.SEVERE
    const val SAVED_PINS_UNREADABLE = "Can't read saved PINs from PIN Unlock"

    fun listSwitchedOn(stored: Map<RiskyAbilityId, StoredSwitch>): List<RiskyAbilityId> =
        RiskyAbilityId.entries.filter { stored[it]?.isOn == true }

    fun listReasons(
        switchedOn: List<RiskyAbilityId>,
        title: (RiskyAbilityId) -> String,
        savedPins: SavedPinList,
        readAppLabel: (String) -> String,
        agents: List<Agent>,
    ): List<Pair<String, RiskLevel>> = buildList {
        switchedOn.forEach { add(title(it) to it.level) }
        savedPins.listAppPackages().forEach { add("PIN saved for ${readAppLabel(it)}" to SAVED_APP_PIN_LEVEL) }
        if (savedPins == SavedPinList.Failed) add(SAVED_PINS_UNREADABLE to SAVED_APP_PIN_LEVEL)
        agents.forEach { listAgentReasons(it, switchedOn).maxByOrNull { reason -> reason.second }?.let(::add) }
    }.sortedByDescending { it.second }

    private fun listAgentReasons(agent: Agent, switchedOn: List<RiskyAbilityId>): List<Pair<String, RiskLevel>> = buildList {
        val name = agent.name
        val settings = agent.settings
        if (settings.code.runsCode) add("$name runs code" to RiskLevel.RAISED)
        if (settings.canAct && settings.canUseAnyApp) add("$name uses any app you haven't hidden" to RiskLevel.RAISED)
        val unasked = settings.sendsUnasked
        unasked.forEach { add("$name ${it.unaskedAction} without asking" to RiskLevel.RAISED) }
        switchedOn.filter { it in settings.riskyAbilities }.maxOfOrNull { it.level }?.let { add("$name uses risky abilities" to it) }
        if (settings.sendsUnaskedAfterReading) add("$name sends without asking, even after reading other people's words" to RiskLevel.HIGH)
    }

    fun level(reasons: List<Pair<String, RiskLevel>>): RiskLevel =
        reasons.maxOfOrNull { it.second } ?: RiskLevel.STANDARD

    data class Strongest(val what: String, val moreCount: Int)

    fun findStrongest(reasons: List<Pair<String, RiskLevel>>): Strongest? =
        reasons.maxByOrNull { it.second }?.let { Strongest(it.first, reasons.size - 1) }
}
