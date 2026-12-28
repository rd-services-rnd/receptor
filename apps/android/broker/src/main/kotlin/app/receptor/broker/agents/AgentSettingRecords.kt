package app.receptor.broker.agents

import app.receptor.broker.risk.Risks
import receptor.core.audit.AgentAuditDetail
import receptor.core.audit.AuditAction
import receptor.core.policy.AgentChange
import receptor.core.policy.AgentPlan
import receptor.core.policy.InternetAccess
import receptor.core.policy.ModeText

internal data class AgentSettingRecord(val action: AuditAction, val detail: String, val outcome: String = "ok")

internal object AgentSettingRecords {
    fun list(agentName: String, change: AgentChange.Single, plan: AgentPlan): List<AgentSettingRecord> {
        fun ability(isOn: Boolean, subject: String) = AgentSettingRecord(if (isOn) AuditAction.ABILITY_ON else AuditAction.ABILITY_OFF, AgentAuditDetail(agentName, subject).toStored())
        fun asking(isOn: Boolean, subject: String) = AgentSettingRecord(if (isOn) AuditAction.ASKING_ON else AuditAction.ASKING_OFF, AgentAuditDetail(agentName, subject).toStored())
        return when (change) {
            is AgentChange.SetActs -> listOf(ability(change.isOn, "making changes"))
            is AgentChange.SetAsksEveryStep -> listOfNotNull(ability(change.isOn, "asking before everything"), ability(isOn = false, RUNNING_CODE).takeIf { plan.stopsCode })
            is AgentChange.SetCode -> listOf(ability(change.isOn, RUNNING_CODE))
            is AgentChange.SetRiskyAbility -> listOf(ability(change.isOn, Risks.titleOf(change.ability)))
            is AgentChange.SetAnyApp ->
                if (change.isOn) listOf(AgentSettingRecord(AuditAction.APP_ALLOW, AgentAuditDetail(agentName, "any app you haven't hidden").toStored(), "approved"))
                else listOf(ability(isOn = false, "using any app you haven't hidden"))
            is AgentChange.SetAsking -> listOf(asking(change.isOn, change.kind.noun))
            is AgentChange.SetAsksAfterReading -> listOf(asking(change.isOn, "after reading other people's words"))
            is AgentChange.SetInternet -> listOfNotNull(findModeRecord(agentName, plan), ability(change.access != InternetAccess.OFF, toInternetSubject(change.access)))
        }
    }

    private fun findModeRecord(agentName: String, plan: AgentPlan): AgentSettingRecord? {
        if (ModeText.toTitle(plan.before.view) == ModeText.toTitle(plan.after.view)) return null
        return AgentSettingRecord(AuditAction.MODE_SET, ModeText.toModeSetDetail(agentName, plan.before.view, plan.after.view))
    }

    private fun toInternetSubject(access: InternetAccess): String = when (access) {
        InternetAccess.OFF -> "internet"
        InternetAccess.ALLOWED_SITES -> "internet on allowed sites"
        InternetAccess.ANY_SITE -> "internet on any site"
    }

    private const val RUNNING_CODE = "running code"
}
