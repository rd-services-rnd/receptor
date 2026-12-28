package receptor.core.features

import receptor.core.events.EventKind
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentRecord
import receptor.core.policy.AgentSettings
import receptor.core.policy.CodeAccess
import receptor.core.policy.InternetAccess
import receptor.core.policy.ModeChoice
import receptor.core.policy.RiskyAbilityId

class Features(private val present: Set<Feature>) {
    fun has(feature: Feature?): Boolean = feature == null || feature in present

    val widestSettings: AgentSettings = AgentMode.FULL_ACCESS.settings.let { full ->
        val withCode = if (has(Feature.CODE)) full else full.copy(code = CodeAccess.NONE, internet = InternetAccess.OFF)
        if (has(Feature.SCREEN_CONTROL)) withCode else withCode.copy(riskyAbilities = emptySet())
    }

    val canAgentsUseRiskyAbilities: Boolean get() = widestSettings.riskyAbilities.isNotEmpty()

    fun listEventKinds(): List<EventKind> = EventKind.entries.filter { has(it.feature) }

    fun listRiskyAbilities(): List<RiskyAbilityId> =
        if (canAgentsUseRiskyAbilities) RiskyAbilityId.entries.filter { has(it.feature) } else listOf(RiskyAbilityId.CAMERA)

    fun offers(mode: AgentMode): Boolean = mode.settings.isNarrowerOrEqual(widestSettings)

    fun listOffered(modes: List<AgentMode>): List<AgentMode> = modes.filter(::offers)

    fun toSubtitle(mode: AgentMode): String = if (has(Feature.SCREEN_CONTROL)) mode.subtitle else mode.subtitleWithoutScreen

    fun toAllowed(record: AgentRecord): AgentRecord {
        if (record.settings.isNarrowerOrEqual(widestSettings)) return record
        val settings = record.settings.toNoWiderThan(widestSettings)
        return AgentRecord(AgentMode.findMatch(settings)?.let(ModeChoice::Named) ?: ModeChoice.Custom, settings)
    }

    companion object {
        val BASE = Features(emptySet())
    }
}
