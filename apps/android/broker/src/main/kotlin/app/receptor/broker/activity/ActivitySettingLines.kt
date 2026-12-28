package app.receptor.broker.activity

import app.receptor.broker.R
import androidx.annotation.StringRes
import receptor.core.audit.AgentAuditDetail
import receptor.core.audit.ModeSetDetail
import receptor.core.audit.RiskAuditDetail
import receptor.core.policy.RiskyAbilityId

internal object ActivitySettingLines {
    fun toAbilityLine(isOn: Boolean, detail: String, getText: (Int, List<Any>) -> String): String {
        val forAgent = AgentAuditDetail.find(detail)
        return when {
            forAgent != null -> getText(pick(isOn, R.string.feed_turned_on_for, R.string.feed_turned_off_for), listOf(forAgent.subject, forAgent.agentName))
            AgentAuditDetail.isAgentDetail(detail) -> getText(pick(isOn, R.string.feed_agent_ability_on, R.string.feed_agent_ability_off), listOf(detail))
            else -> getText(pick(isOn, R.string.feed_turned_on, R.string.feed_turned_off), listOf(detail))
        }
    }

    fun toRiskLine(isOn: Boolean, detail: String, titleOf: (RiskyAbilityId) -> String, getText: (Int, List<Any>) -> String): String {
        val title = when (val risk = RiskAuditDetail.parse(detail)) {
            is RiskAuditDetail.Known -> titleOf(risk.id)
            RiskAuditDetail.Unknown -> RiskAuditDetail.toStoredTitle(detail)
        }
        return getText(pick(isOn, R.string.feed_turned_on, R.string.feed_turned_off), listOf(title))
    }

    fun toModeLine(detail: String, getText: (Int, List<Any>) -> String): String {
        val change = ModeSetDetail.find(detail) ?: return detail
        return getText(R.string.feed_changed_mode, listOf(change.agentName, change.fromTitle, change.toTitle))
    }

    fun toRemovedAppPinLine(detail: String, getText: (Int, List<Any>) -> String): String =
        getText(R.string.feed_app_pin_removed, listOf(detail.substringBeforeLast(": ")))

    fun toModuleLine(@StringRes line: Int, packageName: String, readLabel: (String) -> String, getText: (Int, List<Any>) -> String): String =
        getText(line, listOf(readLabel(packageName)))

    @StringRes
    private fun pick(isOn: Boolean, @StringRes on: Int, @StringRes off: Int): Int = if (isOn) on else off
}
