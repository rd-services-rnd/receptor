package receptor.core.policy

import receptor.core.abilities.AbilityId
import receptor.core.audit.ModeSetDetail
import receptor.core.cli.Outbound
import receptor.core.features.Feature
import receptor.core.features.Features

object ModeText {
    enum class SharedUse { ASKS_EACH_TIME, READS_WITHOUT_ASKING, ACTS_WITHOUT_ASKING }

    fun toSharedUse(settings: AgentSettings, ability: AbilityId): SharedUse = when {
        settings.asksEveryStep -> SharedUse.ASKS_EACH_TIME
        settings.canAct && ability.canActUnasked -> SharedUse.ACTS_WITHOUT_ASKING
        else -> SharedUse.READS_WITHOUT_ASKING
    }

    private const val CUSTOM_TITLE = "Custom"
    private const val CUSTOM_ACCESS = "Custom access"
    const val CUSTOM_SUBTITLE = "Follows the settings you choose"
    private const val ASKS_EVERY_STEP = "every step except basic checks"
    private const val CODE_ACTIVITY_LINE = "Activity doesn't show what agents' own programs do."
    private const val IN_APP_PRESSES_LINE = "Agents can tap inside apps you allowed without asking."

    fun toTitle(view: ModeView): String = when (view) {
        is ModeView.Named -> view.mode.label
        is ModeView.Custom -> view.sameAs?.let { "$CUSTOM_TITLE, same as ${it.label}" } ?: CUSTOM_TITLE
    }

    fun toAccessName(settings: AgentSettings): String = AgentMode.findMatch(settings)?.label ?: CUSTOM_ACCESS

    fun toSubtitle(view: ModeView, features: Features): String = when (view) {
        is ModeView.Named -> features.toSubtitle(view.mode)
        is ModeView.Custom -> CUSTOM_SUBTITLE
    }

    fun toAsks(settings: AgentSettings?, features: Features, owner: String, askingApps: List<String> = emptyList()): String {
        if (settings?.asksEveryStep == true) return if (settings.canAct) ASKS_EVERY_STEP else "$ASKS_EVERY_STEP, and you have read-only access"
        if (settings?.canAct == false) return "nothing, you have read-only access"
        val sends = Outbound.entries.filter { features.has(it.feature) }
        val always = sends.filter { settings == null || settings.asks(it) }.map {
            if (it == Outbound.WEBHOOKS) "triggers that send events out" else it.noun
        }.toMutableList()
        if (settings?.asksAfterReading == true && always.size < sends.size) always += "sends and changes after reading other people's words"
        if (features.has(Feature.SCREEN_CONTROL) && askingApps.isNotEmpty()) always += "taps and typing in ${askingApps.joinToString()}"
        val actions = always.joinToString(", ").ifEmpty { "nothing you send" }
        val firstUse = if (settings?.canUseAnyApp == true) "" else "; the first time in an app"
        return "$actions ($owner's setting)$firstUse"
    }

    fun toModeSetDetail(agent: String, from: ModeView, to: ModeView): String = ModeSetDetail(agent, toTitle(from), toTitle(to)).toStored()

    fun findActivityLine(anyAgentRunsCode: Boolean, showsShellRuns: Boolean): String? = CODE_ACTIVITY_LINE.takeIf { anyAgentRunsCode || showsShellRuns }


    fun toRiskTitle(level: RiskLevel): String = "Risk level: ${level.word}"

    fun toRiskLine(level: RiskLevel): String =
        if (level == RiskLevel.STANDARD) toRiskTitle(level) else "${toRiskTitle(level)}. ${level.meaning}"

    fun listRiskDetails(reasons: List<Pair<String, RiskLevel>>, anyAgentActsWithoutAsking: Boolean): List<String> {
        val strongest = RiskSummary.findStrongest(reasons)
        return listOfNotNull(
            strongest?.what ?: IN_APP_PRESSES_LINE.takeIf { anyAgentActsWithoutAsking },
            strongest?.moreCount?.takeIf { it > 0 }?.let { "and $it more" },
        )
    }
}
